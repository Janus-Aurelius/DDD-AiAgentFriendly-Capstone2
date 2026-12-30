package com.retail.pim.localization.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Append-only regional history and scoped synthetic delivery inbox. */
public final class ReviewedLocaleStore {
    public enum State { DRAFT, REVIEWED, PUBLISHED }
    public record Pin(UUID item, UUID family, UUID sku, UUID release, long releaseVersion,
                      String market, String channel, String locale, long ruleVersion) {}
    public record Revision(long version, State state, String description, BigDecimal lengthMm,
                           UUID evidence, String issuer, String subject, OffsetDateTime recordedAt) {}

    private final JdbcTemplate jdbc;

    public ReviewedLocaleStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Pin lock(Pin pin, boolean create) {
        if (create) {
            jdbc.update("""
                    INSERT INTO localization.reviewed_item (id, family_id, sku_id, base_release_id,
                        base_release_version, market, channel, locale, rule_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, pin.item(), pin.family(), pin.sku(), pin.release(), pin.releaseVersion(),
                    pin.market(), pin.channel(), pin.locale(), pin.ruleVersion());
        }
        return jdbc.query("""
                SELECT * FROM localization.reviewed_item WHERE id = ? FOR UPDATE
                """, (row, index) -> new Pin(row.getObject("id", UUID.class), row.getObject("family_id", UUID.class),
                row.getObject("sku_id", UUID.class), row.getObject("base_release_id", UUID.class),
                row.getLong("base_release_version"), row.getString("market"), row.getString("channel"),
                row.getString("locale"), row.getLong("rule_version")), pin.item()).stream().findFirst().orElse(null);
    }

    public Optional<Revision> latest(UUID item) {
        return jdbc.query("""
                SELECT * FROM localization.reviewed_revision WHERE item_id = ?
                ORDER BY version DESC LIMIT 1
                """, ReviewedLocaleStore::revision, item).stream().findFirst();
    }

    public List<Revision> history(UUID item) {
        return jdbc.query("""
                SELECT * FROM localization.reviewed_revision WHERE item_id = ? ORDER BY version
                """, ReviewedLocaleStore::revision, item);
    }

    public void append(UUID item, long version, State state, String description, BigDecimal lengthMm,
                       UUID evidence, String issuer, String subject) {
        jdbc.update("""
                INSERT INTO localization.reviewed_revision
                    (item_id, version, state, description, length_mm, evidence, actor_issuer, actor_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, item, version, state.name(), description, lengthMm, evidence, issuer, subject);
    }

    public UUID stage(UUID item, long version) {
        UUID event = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO localization.reviewed_outbox (event_id, item_id, version) VALUES (?, ?, ?)
                """, event, item, version);
        return event;
    }

    public boolean deliver(UUID item, UUID event, String consumer) {
        int received = jdbc.update("""
                INSERT INTO localization.reviewed_delivery (consumer_id, event_id)
                SELECT ?, event_id FROM localization.reviewed_outbox WHERE event_id = ? AND item_id = ?
                ON CONFLICT DO NOTHING
                """, consumer, event, item);
        if (received == 0) {
            return false;
        }
        jdbc.update("""
                INSERT INTO localization.reviewed_consumer_projection (consumer_id, item_id, version)
                SELECT ?, item_id, version FROM localization.reviewed_outbox WHERE event_id = ?
                ON CONFLICT (consumer_id, item_id) DO UPDATE SET version = EXCLUDED.version
                WHERE localization.reviewed_consumer_projection.version < EXCLUDED.version
                """, consumer, event);
        return true;
    }

    public Optional<Revision> delivered(UUID item, String consumer) {
        return jdbc.query("""
                SELECT revision.* FROM localization.reviewed_consumer_projection projection
                JOIN localization.reviewed_revision revision ON revision.item_id = projection.item_id
                    AND revision.version = projection.version
                WHERE projection.item_id = ? AND projection.consumer_id = ?
                """, ReviewedLocaleStore::revision, item, consumer).stream().findFirst();
    }

    private static Revision revision(ResultSet row, int index) throws SQLException {
        return new Revision(row.getLong("version"), State.valueOf(row.getString("state")), row.getString("description"),
                row.getBigDecimal("length_mm"), row.getObject("evidence", UUID.class), row.getString("actor_issuer"),
                row.getString("actor_subject"), row.getObject("recorded_at", OffsetDateTime.class));
    }
}
