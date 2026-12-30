package com.retail.pim.catalog.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Catalog ownership of candidate associations and immutable approved campaign reference sets. */
public final class CampaignAssetStore {
    public enum Role { PRIMARY, GALLERY }
    public record Pin(UUID id, UUID family, UUID sku, UUID release, long releaseVersion,
                      UUID regionalItem, long regionalVersion, String locale, String market, String channel,
                      String destination, String purpose, OffsetDateTime start, OffsetDateTime end) {}
    public record Reference(UUID asset, long assetVersion, UUID licence, UUID evidence, Role role, boolean approved) {}
    public record Revision(long version, boolean approved, String issuer, String subject, OffsetDateTime recordedAt) {}

    private final JdbcTemplate jdbc;

    public CampaignAssetStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Pin> lock(Pin pin, boolean create) {
        if (create) {
            jdbc.update("""
                    INSERT INTO catalog.campaign_asset_set
                        (id, family_id, sku_id, release_id, release_version, regional_item_id, regional_version,
                         locale, market, channel, destination, purpose, campaign_start, campaign_end)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, pin.id(), pin.family(), pin.sku(), pin.release(), pin.releaseVersion(), pin.regionalItem(),
                    pin.regionalVersion(), pin.locale(), pin.market(), pin.channel(), pin.destination(), pin.purpose(),
                    pin.start(), pin.end());
        }
        return jdbc.query("""
                SELECT * FROM catalog.campaign_asset_set WHERE id = ? FOR UPDATE
                """, (row, n) -> new Pin(row.getObject("id", UUID.class), row.getObject("family_id", UUID.class),
                row.getObject("sku_id", UUID.class), row.getObject("release_id", UUID.class), row.getLong("release_version"),
                row.getObject("regional_item_id", UUID.class), row.getLong("regional_version"), row.getString("locale"),
                row.getString("market"), row.getString("channel"), row.getString("destination"), row.getString("purpose"),
                row.getObject("campaign_start", OffsetDateTime.class), row.getObject("campaign_end", OffsetDateTime.class)),
                pin.id()).stream().findFirst();
    }

    public Optional<Revision> latest(UUID id) {
        return jdbc.query("""
                SELECT version, approved, issuer, subject, recorded_at FROM catalog.campaign_asset_revision
                WHERE set_id = ? ORDER BY version DESC LIMIT 1
                """, CampaignAssetStore::revision, id).stream().findFirst();
    }

    public List<Revision> history(UUID id) {
        return jdbc.query("""
                SELECT version, approved, issuer, subject, recorded_at FROM catalog.campaign_asset_revision
                WHERE set_id = ? ORDER BY version
                """, CampaignAssetStore::revision, id);
    }

    public List<Reference> references(UUID id, long version) {
        return jdbc.query("""
                SELECT asset_id, asset_version, licence_id, evidence_id, role, approved
                FROM catalog.campaign_asset_reference WHERE set_id = ? AND version = ? ORDER BY asset_id
                """, (row, n) -> new Reference(row.getObject("asset_id", UUID.class), row.getLong("asset_version"),
                row.getObject("licence_id", UUID.class), row.getObject("evidence_id", UUID.class),
                Role.valueOf(row.getString("role")), row.getBoolean("approved")), id, version);
    }

    public void append(UUID id, long version, boolean approved, String issuer, String subject,
                       List<Reference> references) {
        jdbc.update("""
                INSERT INTO catalog.campaign_asset_revision (set_id, version, approved, issuer, subject)
                VALUES (?, ?, ?, ?, ?)
                """, id, version, approved, issuer, subject);
        for (var reference : references) {
            jdbc.update("""
                    INSERT INTO catalog.campaign_asset_reference
                        (set_id, version, asset_id, asset_version, licence_id, evidence_id, role, approved)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, version, reference.asset(), reference.assetVersion(), reference.licence(),
                    reference.evidence(), reference.role().name(), reference.approved());
        }
    }
    private static Revision revision(ResultSet row, int index) throws SQLException {
        return new Revision(row.getLong("version"), row.getBoolean("approved"), row.getString("issuer"),
                row.getString("subject"), row.getObject("recorded_at", OffsetDateTime.class));
    }
}
