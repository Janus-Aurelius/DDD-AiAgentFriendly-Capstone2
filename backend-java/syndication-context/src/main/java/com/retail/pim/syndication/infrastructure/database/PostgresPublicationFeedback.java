package com.retail.pim.syndication.infrastructure.database;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Channel-owned attempt and feedback ledger for an explicitly assembled lab consumer. */
public final class PostgresPublicationFeedback {
    public enum Outcome { ACCEPTED, REJECTED }
    public enum Result { RECORDED, DUPLICATE, UNMATCHED, CONFLICT }
    public enum Status { PENDING, ACCEPTED, REJECTED, CONFLICT }
    public record Attempt(String destination, UUID requestId, UUID family, UUID sku, UUID releaseId,
                          long releaseVersion, UUID releaseEventId, String market, String channel,
                          String mappingVersion, String listingLocale) {}
    public record Feedback(UUID requestId, UUID messageId, Outcome outcome, String reasonCode,
                           UUID evidenceId, OffsetDateTime occurredAt) {}
    public record Receipt(Feedback feedback, String issuer, String subject, boolean matched, OffsetDateTime recordedAt) {}
    public record Evidence(Attempt attempt, Status status, List<Receipt> receipts) {}

    private final JdbcTemplate jdbc;

    public PostgresPublicationFeedback(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean lockDestination(String destination, String mappingVersion, String locale) {
        jdbc.update("""
                INSERT INTO syndication.publication_destination (code, mapping_version, listing_locale)
                VALUES (?, ?, ?) ON CONFLICT DO NOTHING
                """, destination, mappingVersion, locale);
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT mapping_version = ? AND listing_locale = ?
                FROM syndication.publication_destination WHERE code = ? FOR UPDATE
                """, Boolean.class, mappingVersion, locale, destination));
    }

    public Optional<Attempt> attempt(String destination, UUID request) {
        return jdbc.query("""
                SELECT * FROM syndication.publication_attempt WHERE destination = ? AND request_id = ?
                """, (row, n) -> new Attempt(destination, request, row.getObject("family_id", UUID.class),
                row.getObject("sku_id", UUID.class), row.getObject("release_id", UUID.class),
                row.getLong("release_version"), row.getObject("release_event_id", UUID.class),
                row.getString("market"), row.getString("channel"), row.getString("mapping_version"), row.getString("listing_locale")), destination, request)
                .stream().findFirst();
    }

    public Attempt record(Attempt attempt, String issuer, String subject) {
        jdbc.update("""
                INSERT INTO syndication.publication_attempt
                    (destination, request_id, family_id, sku_id, release_id, release_version,
                     release_event_id, market, channel, mapping_version, listing_locale, submitter_issuer, submitter_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, attempt.destination(), attempt.requestId(), attempt.family(), attempt.sku(), attempt.releaseId(),
                attempt.releaseVersion(), attempt.releaseEventId(), attempt.market(), attempt.channel(),
                attempt.mappingVersion(), attempt.listingLocale(), issuer, subject);
        return attempt(attempt.destination(), attempt.requestId()).orElseThrow();
    }

    public Result receive(String destination, Feedback feedback, String issuer, String subject) {
        boolean matched = attempt(destination, feedback.requestId()).isPresent();
        int inserted = jdbc.update("""
                INSERT INTO syndication.publication_feedback
                    (destination, message_id, request_id, outcome, reason_code, evidence_id,
                     source_occurred_at, source_issuer, source_subject, matched_on_receipt)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, destination, feedback.messageId(), feedback.requestId(), feedback.outcome().name(),
                feedback.reasonCode(), feedback.evidenceId(), feedback.occurredAt(), issuer, subject, matched);
        if (inserted == 0) {
            return Result.DUPLICATE;
        }
        if (!matched) {
            return Result.UNMATCHED;
        }
        return status(destination, feedback.requestId()) == Status.CONFLICT ? Result.CONFLICT : Result.RECORDED;
    }

    public Optional<Evidence> evidence(String destination, UUID request) {
        return attempt(destination, request).map(attempt -> new Evidence(attempt, status(destination, request), jdbc.query("""
                SELECT * FROM syndication.publication_feedback WHERE destination = ? AND request_id = ?
                ORDER BY recorded_at, message_id
                """, (row, n) -> new Receipt(new Feedback(request, row.getObject("message_id", UUID.class),
                Outcome.valueOf(row.getString("outcome")), row.getString("reason_code"),
                row.getObject("evidence_id", UUID.class), row.getObject("source_occurred_at", OffsetDateTime.class)),
                row.getString("source_issuer"), row.getString("source_subject"),
                row.getBoolean("matched_on_receipt"), row.getObject("recorded_at", OffsetDateTime.class)),
                destination, request)));
    }

    public Optional<UUID> latest(String destination, UUID sku) {
        return jdbc.queryForList("""
                SELECT request_id FROM syndication.publication_attempt WHERE destination = ? AND sku_id = ?
                ORDER BY ordinal DESC LIMIT 1
                """, UUID.class, destination, sku).stream().findFirst();
    }

    private Status status(String destination, UUID request) {
        return jdbc.queryForObject("""
                SELECT CASE WHEN bool_or(
                    (SELECT count(*) FROM syndication.publication_feedback sibling
                        WHERE sibling.destination = feedback.destination AND sibling.message_id = feedback.message_id) > 1
                    ) OR count(DISTINCT outcome) > 1 THEN 'CONFLICT'
                    ELSE COALESCE(min(outcome), 'PENDING') END
                FROM syndication.publication_feedback feedback
                WHERE destination = ? AND request_id = ? AND matched_on_receipt
                """, (row, n) -> Status.valueOf(row.getString(1)), destination, request);
    }
}
