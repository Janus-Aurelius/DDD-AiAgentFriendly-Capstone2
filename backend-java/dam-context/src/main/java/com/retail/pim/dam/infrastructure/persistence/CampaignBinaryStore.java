package com.retail.pim.dam.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class CampaignBinaryStore {
    public enum Phase { RESERVED, ORIGINAL_STORED, READY, ABANDONED }
    public record Identity(UUID asset, long revision) {}
    public record Binary(UUID id, Identity identity, String originalSha256, int originalSize, UUID renditionId,
                         String specification, String renditionSha256, Integer renditionSize, Integer width,
                         Integer height, Phase phase, long generation) {
        public String originalKey() {
            return "original/" + id;
        }

        public String renditionKey() {
            return "thumbnail/" + renditionId;
        }
    }

    private final JdbcTemplate jdbc;

    public CampaignBinaryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void reserve(Identity identity, String sha256, int length, String specification, OffsetDateTime now,
                        String issuer, String subject) {
        jdbc.update("""
                INSERT INTO dam.campaign_binary
                    (id, asset_id, asset_version, original_sha256, original_size, rendition_id, specification,
                     phase, reserved_at, reserved_by_issuer, reserved_by_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'RESERVED', ?, ?, ?) ON CONFLICT (asset_id, asset_version) DO NOTHING
                """, UUID.randomUUID(), identity.asset(), identity.revision(), sha256, length, UUID.randomUUID(),
                specification, now, issuer, subject);
    }

    public Optional<Binary> find(Identity identity) {
        return jdbc.query("SELECT * FROM dam.campaign_binary WHERE asset_id = ? AND asset_version = ?",
                CampaignBinaryStore::binary, identity.asset(), identity.revision()).stream().findFirst();
    }

    public Optional<Binary> claim(Binary current, OffsetDateTime now) {
        return jdbc.query("""
                UPDATE dam.campaign_binary SET generation = generation + 1, lease_until = ?,
                    upload_attempts = upload_attempts + CASE WHEN phase = 'RESERVED' THEN 1 ELSE 0 END,
                    rendition_attempts = rendition_attempts + CASE WHEN phase = 'ORIGINAL_STORED' THEN 1 ELSE 0 END
                WHERE id = ? AND phase = ? AND (lease_until IS NULL OR lease_until <= ?)
                  AND ((phase = 'RESERVED' AND upload_attempts < 3)
                    OR (phase = 'ORIGINAL_STORED' AND rendition_attempts < 3))
                RETURNING *
                """, CampaignBinaryStore::binary, now.plusSeconds(30), current.id(), current.phase().name(), now)
                .stream().findFirst();
    }

    public boolean originalStored(Binary claim, OffsetDateTime now) {
        return jdbc.update("""
                UPDATE dam.campaign_binary SET phase = 'ORIGINAL_STORED', lease_until = NULL, original_verified_at = ?
                WHERE id = ? AND generation = ? AND phase = 'RESERVED'
                """, now, claim.id(), claim.generation()) == 1;
    }

    public boolean ready(Binary claim, String digest, int length, int width, int height, OffsetDateTime now) {
        return jdbc.update("""
                UPDATE dam.campaign_binary SET phase = 'READY', lease_until = NULL,
                    rendition_sha256 = ?, rendition_size = ?, width = ?, height = ?, rendition_verified_at = ?
                WHERE id = ? AND generation = ? AND phase = 'ORIGINAL_STORED'
                """, digest, length, width, height, now, claim.id(), claim.generation()) == 1;
    }

    public void release(Binary claim) {
        jdbc.update("UPDATE dam.campaign_binary SET lease_until = NULL WHERE id = ? AND generation = ?",
                claim.id(), claim.generation());
    }

    public Optional<Binary> abandon(Identity identity, OffsetDateTime now) {
        return jdbc.query("""
                UPDATE dam.campaign_binary SET phase = 'ABANDONED', generation = generation + 1, lease_until = NULL
                WHERE asset_id = ? AND asset_version = ? AND (
                    phase = 'ABANDONED' OR (phase = 'RESERVED' AND reserved_at <= ?
                        AND (lease_until IS NULL OR lease_until <= ?)))
                RETURNING *
                """, CampaignBinaryStore::binary, identity.asset(), identity.revision(), now.minusMinutes(1), now)
                .stream().findFirst();
    }

    private static Binary binary(ResultSet row, int index) throws SQLException {
        return new Binary(row.getObject("id", UUID.class),
                new Identity(row.getObject("asset_id", UUID.class), row.getLong("asset_version")),
                row.getString("original_sha256"), row.getInt("original_size"), row.getObject("rendition_id", UUID.class),
                row.getString("specification"), row.getString("rendition_sha256"),
                row.getObject("rendition_size", Integer.class), row.getObject("width", Integer.class),
                row.getObject("height", Integer.class), Phase.valueOf(row.getString("phase")), row.getLong("generation"));
    }
}
