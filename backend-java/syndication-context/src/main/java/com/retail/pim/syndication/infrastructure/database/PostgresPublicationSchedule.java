package com.retail.pim.syndication.infrastructure.database;

import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

public final class PostgresPublicationSchedule {
    public enum State { SCHEDULED, WITHHELD, DISPATCHING, RETRYING, ACKNOWLEDGED, FAILED, SUPERSEDED, UNCERTAIN }
    public record Plan(UUID request, Key key, UUID family, UUID sku, UUID release, long version,
                       OffsetDateTime embargo, String intention) {}
    public record Work(Plan plan, State state, long generation, int sends, int checks, boolean sendStarted) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public PostgresPublicationSchedule(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(manager);
    }

    public void schedule(Plan plan) {
        transaction.executeWithoutResult(status -> {
            int inserted = jdbc.update("""
                    INSERT INTO syndication.publication_schedule (request_id, source_id, destination, external_item,
                        family_id, sku_id, release_id, release_version, embargo_at, intention, state, due_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SCHEDULED', ?) ON CONFLICT DO NOTHING
                    """, plan.request(), plan.key().source(), plan.key().destination(), plan.key().item(), plan.family(),
                    plan.sku(), plan.release(), plan.version(), plan.embargo(), plan.intention(), plan.embargo());
            if (inserted == 1) {
                audit(plan.request(), 0, State.SCHEDULED, null);
            } else if (!find(plan.request()).orElseThrow().plan().equals(plan)) {
                throw new IllegalArgumentException("Schedule identity already in use");
            }
        });
    }

    public Optional<Work> find(UUID request) {
        return jdbc.query("SELECT * FROM syndication.publication_schedule WHERE request_id = ?",
                PostgresPublicationSchedule::work, request).stream().findFirst();
    }

    public Optional<Work> claim(OffsetDateTime now) {
        return transaction.execute(status -> jdbc.query("""
                WITH candidate AS (
                    SELECT request_id, state AS previous_state, send_started AS previous_send FROM syndication.publication_schedule
                    WHERE embargo_at <= ? AND (
                        (state IN ('SCHEDULED','WITHHELD','RETRYING') AND due_at <= ?)
                        OR (state = 'DISPATCHING' AND lease_until <= ?)
                        OR (state = 'UNCERTAIN' AND checks < 3 AND due_at <= ?))
                    ORDER BY due_at, request_id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE syndication.publication_schedule schedule
                SET state = 'DISPATCHING', generation = generation + 1, lease_until = ?, send_started = FALSE
                FROM candidate WHERE schedule.request_id = candidate.request_id
                RETURNING schedule.*, candidate.previous_state, candidate.previous_send
                """, (row, index) -> new Work(work(row, index).plan(), State.valueOf(row.getString("previous_state")),
                row.getLong("generation"), row.getInt("sends"), row.getInt("checks"), row.getBoolean("previous_send")),
                now, now, now, now, now.plusSeconds(15)).stream().findFirst().map(work -> {
                    audit(work.plan().request(), work.generation(), State.DISPATCHING, "CLAIMED");
                    return work;
                }));
    }

    public boolean beginSend(Work work, OffsetDateTime now) {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            int changed = jdbc.update("""
                    UPDATE syndication.publication_schedule SET sends = sends + 1, send_started = TRUE
                    WHERE request_id = ? AND generation = ? AND state = 'DISPATCHING'
                      AND lease_until > ? AND sends < 3
                    """, work.plan().request(), work.generation(), now);
            if (changed == 1) {
                audit(work.plan().request(), work.generation(), State.DISPATCHING, "SEND_STARTED");
            }
            return changed == 1;
        }));
    }

    public void finish(Work work, State next, String reason, OffsetDateTime due, boolean checked) {
        transaction.executeWithoutResult(status -> {
            int changed = jdbc.update("""
                    UPDATE syndication.publication_schedule SET state = ?, reason = ?, due_at = ?,
                        lease_until = NULL, checks = checks + ?
                    WHERE request_id = ? AND generation = ? AND state = 'DISPATCHING'
                    """, next.name(), reason, due, checked ? 1 : 0, work.plan().request(), work.generation());
            if (changed == 1) {
                audit(work.plan().request(), work.generation(), next, reason);
            }
        });
    }

    private void audit(UUID request, long generation, State state, String reason) {
        jdbc.update("""
                INSERT INTO syndication.publication_schedule_transition (request_id, generation, state, reason)
                VALUES (?, ?, ?, ?)
                """, request, generation, state.name(), reason);
    }

    private static Work work(ResultSet row, int index) throws SQLException {
        var plan = new Plan(row.getObject("request_id", UUID.class),
                new Key(row.getString("source_id"), row.getString("destination"), row.getString("external_item")),
                row.getObject("family_id", UUID.class), row.getObject("sku_id", UUID.class),
                row.getObject("release_id", UUID.class), row.getLong("release_version"),
                row.getObject("embargo_at", OffsetDateTime.class), row.getString("intention"));
        return new Work(plan, State.valueOf(row.getString("state")), row.getLong("generation"),
                row.getInt("sends"), row.getInt("checks"), row.getBoolean("send_started"));
    }
}
