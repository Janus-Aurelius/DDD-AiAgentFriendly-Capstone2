package com.retail.pim.catalog.infrastructure.persistence;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** One acknowledged sender for the v1 outbox. Each claim and send has its own database transaction. */
public final class RecoveryFactRelay {
    private static final int ACK_WAIT_SECONDS = 6;

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;

    private record Row(UUID id, UUID familyId, String topic, String envelope) {}

    public RecoveryFactRelay(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean relayNext() {
        return Boolean.TRUE.equals(transactions.execute(status -> jdbc.query("""
                SELECT candidate.event_id, candidate.family_id, candidate.topic, candidate.envelope::text
                FROM catalog.recovery_fact_outbox candidate
                WHERE candidate.status = 'PENDING' AND candidate.retry_at <= clock_timestamp()
                  AND NOT EXISTS (
                      SELECT 1 FROM catalog.recovery_fact_outbox predecessor
                      WHERE predecessor.family_id = candidate.family_id
                        AND predecessor.sequence < candidate.sequence AND predecessor.status <> 'ACKNOWLEDGED'
                  )
                ORDER BY candidate.retry_at, candidate.recorded_at, candidate.event_id
                LIMIT 1 FOR UPDATE OF candidate SKIP LOCKED
                """, (row, index) -> new Row(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                row.getString(3), row.getString(4))).stream().findFirst().map(this::deliver).orElse(false)));
    }

    private boolean deliver(Row row) {
        java.util.concurrent.CompletableFuture<org.springframework.kafka.support.SendResult<String, String>> pending;
        try {
            pending = kafka.send(row.topic(), row.familyId().toString(), row.envelope());
        } catch (RuntimeException unavailable) {
            return failed(row, "SEND_FAILED");
        }

        RecordMetadata ack;
        try {
            ack = pending.get(ACK_WAIT_SECONDS, TimeUnit.SECONDS).getRecordMetadata();
        } catch (ExecutionException rejected) {
            return failed(row, "ACK_FAILED");
        } catch (TimeoutException uncertain) {
            return failed(row, "ACK_TIMEOUT");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Recovery fact relay interrupted", interrupted);
        }
        if (!ack.hasOffset()) {
            return failed(row, "ACK_FAILED");
        }

        jdbc.update("""
                UPDATE catalog.recovery_fact_outbox
                SET status = 'ACKNOWLEDGED', acknowledged_at = clock_timestamp(), broker_partition = ?, broker_offset = ?
                WHERE event_id = ?
                """, ack.partition(), ack.offset(), row.id());
        return true;
    }

    private boolean failed(Row row, String reason) {
        jdbc.update("""
                UPDATE catalog.recovery_fact_outbox
                SET attempts = attempts + 1, last_failure = ?,
                    status = CASE WHEN attempts + 1 >= 5 THEN 'FAILED' ELSE 'PENDING' END,
                    retry_at = clock_timestamp() + (attempts + 1) * interval '2 seconds'
                WHERE event_id = ?
                """, reason, row.id());
        return true;
    }

    /** Authorized operator tooling may redrive a capped row once with its original identity. */
    public boolean redrive(UUID eventId, String reason) {
        if (eventId == null || reason == null || reason.isBlank() || reason.length() > 256) {
            throw new IllegalArgumentException("Redrive requires an event ID and bounded operator reason");
        }
        return Boolean.TRUE.equals(transactions.execute(status -> jdbc.update("""
                UPDATE catalog.recovery_fact_outbox
                SET status = 'PENDING', attempts = 0, retry_at = clock_timestamp(),
                    redrive_count = redrive_count + 1, redrive_reason = ?
                WHERE event_id = ? AND status = 'FAILED' AND redrive_count = 0
                """, reason, eventId) == 1));
    }
}
