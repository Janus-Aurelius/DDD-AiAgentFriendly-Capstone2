package com.retail.pim.bootstrap.workers;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.Objects;

/** Internal operational snapshot of the durable recovery delivery path. */
public final class RecoveryDeliveryStatus {
    public record Snapshot(long pending, long retrying, long failed, Long oldestPendingSeconds,
                           long unresolvedQuarantine, long familiesBehind, long maximumSequenceLag) {}

    private final JdbcTemplate jdbc;

    public RecoveryDeliveryStatus(DataSource dataSource) {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(2);
    }

    public Snapshot inspect() {
        return Objects.requireNonNull(jdbc.queryForObject("""
                WITH delivery AS (
                    SELECT count(*) FILTER (WHERE status = 'PENDING') AS pending,
                           count(*) FILTER (WHERE status = 'PENDING' AND attempts > 0) AS retrying,
                           count(*) FILTER (WHERE status = 'FAILED') AS failed,
                           greatest(0, extract(epoch FROM statement_timestamp() -
                               min(recorded_at) FILTER (WHERE status = 'PENDING')))::bigint AS oldest
                    FROM catalog.recovery_fact_outbox
                    WHERE status <> 'ACKNOWLEDGED'
                ), lag AS (
                    SELECT h.last_sequence - coalesce(c.last_sequence, 0) AS missing
                    FROM catalog.recovery_fact_counter h
                    LEFT JOIN syndication.recovery_cursor c USING (family_id)
                )
                SELECT pending, retrying, failed, CASE WHEN pending > 0 THEN oldest END,
                       (SELECT count(*) FROM syndication.recovery_quarantine WHERE resolved_at IS NULL),
                       (SELECT count(*) FROM lag WHERE missing > 0),
                       (SELECT coalesce(max(missing) FILTER (WHERE missing > 0), 0) FROM lag)
                FROM delivery
                """, (row, index) -> new Snapshot(row.getLong(1), row.getLong(2), row.getLong(3),
                row.getObject(4, Long.class), row.getLong(5), row.getLong(6), row.getLong(7))));
    }
}
