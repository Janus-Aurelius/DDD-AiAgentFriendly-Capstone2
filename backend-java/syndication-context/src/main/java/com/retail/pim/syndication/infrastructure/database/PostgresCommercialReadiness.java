package com.retail.pim.syndication.infrastructure.database;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class PostgresCommercialReadiness {
    public record Key(String source, String destination, String item) {}
    public record Snapshot(long version, OffsetDateTime sourceAt, BigDecimal price, String currency, Integer ats) {}
    public record Observation(Snapshot snapshot, boolean conflicting) {}
    public enum Receipt { RECORDED, DUPLICATE, CONFLICT }

    private final JdbcTemplate jdbc;

    public PostgresCommercialReadiness(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Receipt receive(Key key, Snapshot snapshot, String issuer, String subject) {
        int inserted = jdbc.update("""
                INSERT INTO syndication.commercial_observation
                    (source_id, destination, external_item, source_version, source_at, price, currency, ats, issuer, subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, key.source(), key.destination(), key.item(), snapshot.version(), snapshot.sourceAt(),
                snapshot.price(), snapshot.currency(), snapshot.ats(), issuer, subject);
        if (inserted == 1) {
            return Receipt.RECORDED;
        }
        int conflicts = jdbc.update("""
                UPDATE syndication.commercial_observation SET conflicting = TRUE
                WHERE source_id = ? AND destination = ? AND external_item = ? AND source_version = ?
                  AND (source_at IS DISTINCT FROM ? OR price IS DISTINCT FROM ? OR currency IS DISTINCT FROM ?
                       OR ats IS DISTINCT FROM ? OR issuer <> ? OR subject <> ?)
                """, key.source(), key.destination(), key.item(), snapshot.version(), snapshot.sourceAt(),
                snapshot.price(), snapshot.currency(), snapshot.ats(), issuer, subject);
        return conflicts == 0 ? Receipt.DUPLICATE : Receipt.CONFLICT;
    }

    public Optional<Observation> latest(Key key) {
        return jdbc.query("""
                SELECT source_version, source_at, price, currency, ats, conflicting
                FROM syndication.commercial_observation
                WHERE source_id = ? AND destination = ? AND external_item = ?
                ORDER BY source_version DESC LIMIT 1
                """, (row, index) -> new Observation(new Snapshot(row.getLong("source_version"),
                row.getObject("source_at", OffsetDateTime.class), row.getBigDecimal("price"),
                row.getString("currency"), row.getObject("ats", Integer.class)), row.getBoolean("conflicting")),
                key.source(), key.destination(), key.item()).stream().findFirst();
    }

    public void recordEvaluation(UUID id, Key key, UUID sku, Long version, UUID release, UUID request,
                                 String listingOutcome, String reason, boolean purchase, OffsetDateTime evaluatedAt) {
        jdbc.update("""
                INSERT INTO syndication.commercial_readiness_evaluation
                    (id, source_id, destination, external_item, sku_id, source_version, release_id,
                     listing_request_id, listing_outcome, reason, purchase_candidate, evaluated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, key.source(), key.destination(), key.item(), sku, version, release, request,
                listingOutcome, reason, purchase, evaluatedAt);
    }
}
