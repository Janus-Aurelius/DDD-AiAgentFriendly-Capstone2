package com.retail.pim.bootstrap.workers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaOperations;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxReconciliationSweeperTest {

    private JdbcOperations jdbcTemplate;
    private KafkaOperations<String, String> kafkaTemplate;
    private OutboxReconciliationSweeper sweeper;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcOperations.class);
        @SuppressWarnings("unchecked")
        KafkaOperations<String, String> mockKafka = mock(KafkaOperations.class);
        kafkaTemplate = mockKafka;
        sweeper = new OutboxReconciliationSweeper(jdbcTemplate, kafkaTemplate);
    }

    @Test
    @DisplayName("sweep should query stale outbox events across all 5 schemas with parameterized cutoff, dispatch to Kafka, and mark completed")
    void shouldSweepAndReconcileStaleEventsAcrossAllSchemas() {
        UUID complianceEventId = UUID.randomUUID();
        OutboxReconciliationSweeper.ReconciledOutboxEvent complianceEvent = new OutboxReconciliationSweeper.ReconciledOutboxEvent(
                complianceEventId,
                "compliance",
                "ProductLotRecallInitiatedEvent",
                "{\"sku\":\"SKU-01\"}",
                "compliance.report.events.qos",
                "SKU-01"
        );
        UUID damEventId = UUID.randomUUID();
        OutboxReconciliationSweeper.ReconciledOutboxEvent damEvent = new OutboxReconciliationSweeper.ReconciledOutboxEvent(
                damEventId,
                "dam",
                "AssetUploadedEvent",
                "{\"assetId\":\"A-1\"}",
                "dam.asset.events",
                "A-1"
        );

        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Timestamp.class)))
                .thenReturn(List.of()) // catalog
                .thenReturn(List.of(complianceEvent)) // compliance
                .thenReturn(List.of()) // syndication
                .thenReturn(List.of(damEvent)) // dam
                .thenReturn(List.of()); // localization

        int count = sweeper.sweep();

        assertEquals(2, count);
        verify(jdbcTemplate, times(5)).query(anyString(), any(RowMapper.class), any(Timestamp.class));
        verify(kafkaTemplate, times(1)).send(eq("compliance.report.events.qos"), eq("SKU-01"), eq("{\"sku\":\"SKU-01\"}"));
        verify(kafkaTemplate, times(1)).send(eq("dam.asset.events"), eq("A-1"), eq("{\"assetId\":\"A-1\"}"));
        verify(jdbcTemplate, times(1)).update(contains("UPDATE compliance.outbox_event SET completed_at = ?"), any(Timestamp.class), eq(complianceEventId));
        verify(jdbcTemplate, times(1)).update(contains("UPDATE dam.outbox_event SET completed_at = ?, processed_at = ?, status = 'PROCESSED'"), any(Timestamp.class), any(Timestamp.class), eq(damEventId));
    }
}
