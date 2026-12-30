package com.retail.pim.syndication.infrastructure.database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Channel-owned withdrawal state. All mutations are called within a short transaction. */
public final class PostgresWithdrawal {
    public enum State { REQUESTED, PENDING, CONFIRMED, REJECTED, RETRYING, UNKNOWN, SUPERSEDED }
    public record Work(UUID id, String destination, UUID publication, UUID hold, long holdVersion,
                       UUID listing, State state, long generation, int polls) {}
    private final JdbcTemplate jdbc;

    public PostgresWithdrawal(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID request(String destination, UUID publication, UUID hold, long version, OffsetDateTime now) {
        var id = UUID.randomUUID();
        if (jdbc.update("""
                INSERT INTO syndication.publication_withdrawal
                    (id, destination, publication_request, hold_id, hold_version, state, due_at)
                VALUES (?, ?, ?, ?, ?, 'REQUESTED', ?) ON CONFLICT DO NOTHING
                """, id, destination, publication, hold, version, now) == 1) {
            audit(id, 0, State.REQUESTED, null);
            return id;
        }
        return jdbc.queryForObject("""
                SELECT id FROM syndication.publication_withdrawal
                WHERE destination = ? AND publication_request = ? AND hold_id = ? AND hold_version = ?
                """, UUID.class, destination, publication, hold, version);
    }

    public Optional<Work> claim(OffsetDateTime now) {
        return jdbc.query("""
                WITH due AS (
                    SELECT id FROM syndication.publication_withdrawal
                    WHERE state IN ('REQUESTED','RETRYING','PENDING','UNKNOWN')
                      AND due_at <= ? AND (lease_until IS NULL OR lease_until <= ?) AND polls < 6
                    ORDER BY due_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE syndication.publication_withdrawal w SET generation = generation + 1, polls = polls + 1,
                    lease_until = ? FROM due WHERE w.id = due.id RETURNING w.*
                """, PostgresWithdrawal::work, now, now, now.plusSeconds(15)).stream().findFirst();
    }

    public boolean pin(Work work, UUID listing, OffsetDateTime now) {
        int changed = jdbc.update("""
                UPDATE syndication.publication_withdrawal SET external_listing = ?, state = 'UNKNOWN'
                WHERE id = ? AND generation = ? AND external_listing IS NULL AND lease_until > ?
                """, listing, work.id(), work.generation(), now);
        if (changed == 1) {
            audit(work.id(), work.generation(), State.UNKNOWN, null);
        }
        return changed == 1;
    }

    public void finish(Work work, State state, UUID evidence, OffsetDateTime due) {
        if (work.polls() >= 6 && (state == State.PENDING || state == State.RETRYING)) {
            state = State.UNKNOWN;
        }
        if (jdbc.update("""
                UPDATE syndication.publication_withdrawal SET state = ?, due_at = ?, lease_until = NULL
                WHERE id = ? AND generation = ?
                """, state.name(), due, work.id(), work.generation()) == 1) {
            audit(work.id(), work.generation(), state, evidence);
        }
    }

    private void audit(UUID id, long generation, State state, UUID evidence) {
        jdbc.update("""
                INSERT INTO syndication.publication_withdrawal_event (withdrawal_id, generation, state, evidence_id)
                VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, id, generation, state.name(), evidence);
    }

    private static Work work(ResultSet row, int index) throws SQLException {
        return new Work(row.getObject("id", UUID.class), row.getString("destination"),
                row.getObject("publication_request", UUID.class), row.getObject("hold_id", UUID.class),
                row.getLong("hold_version"), row.getObject("external_listing", UUID.class),
                State.valueOf(row.getString("state")), row.getLong("generation"), row.getInt("polls"));
    }
}
