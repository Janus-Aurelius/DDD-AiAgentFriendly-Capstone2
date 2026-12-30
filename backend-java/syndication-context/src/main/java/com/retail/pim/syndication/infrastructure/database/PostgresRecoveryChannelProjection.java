package com.retail.pim.syndication.infrastructure.database;

import com.retail.pim.syndication.application.projections.RecoveryChannelProjection;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresRecoveryChannelProjection implements RecoveryChannelProjection {
    private final JdbcTemplate jdbc;

    public PostgresRecoveryChannelProjection(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public View find(UUID familyId, UUID skuId) {
        if (familyId == null || skuId == null) {
            return new View(0, State.UNKNOWN, null);
        }

        // A single MVCC snapshot ties the visibility decision to the reported stream cursor.
        return jdbc.queryForObject("""
                WITH target AS (SELECT ?::uuid AS family_id, ?::uuid AS sku_id),
                current_release AS (
                    SELECT e.envelope FROM syndication.recovery_effect e, target t
                    WHERE e.family_id = t.family_id AND e.effect_key = 'release'
                ),
                member AS (
                    SELECT r.envelope, sku.value
                    FROM current_release r
                    CROSS JOIN LATERAL jsonb_array_elements(r.envelope->'data'->'skus') sku
                    CROSS JOIN target t
                    WHERE (sku.value->>'skuId')::uuid = t.sku_id
                ),
                holds AS (
                    SELECT e.envelope FROM syndication.recovery_effect e, target t
                    WHERE e.family_id = t.family_id AND e.effect_key LIKE 'hold/%'
                      AND (e.envelope->'data'->>'skuId' IS NULL OR (e.envelope->'data'->>'skuId')::uuid = t.sku_id)
                )
                SELECT coalesce(c.last_sequence, 0) AS cursor,
                    CASE
                        WHEN EXISTS (SELECT 1 FROM syndication.recovery_quarantine q
                            WHERE q.resolved_at IS NULL AND (q.family_id IS NULL OR q.family_id = t.family_id))
                            THEN 'RECOVERY_REQUIRED'
                        WHEN c.last_sequence IS NULL OR c.last_sequence = 0 THEN 'UNKNOWN'
                        WHEN EXISTS (SELECT 1 FROM syndication.recovery_effect e
                            WHERE e.family_id = t.family_id AND e.effect_key = 'retirement/' || t.sku_id)
                            THEN 'RETIRED'
                        WHEN EXISTS (SELECT 1 FROM holds WHERE envelope->'data'->>'state' = 'WITHHELD')
                            THEN 'WITHHELD'
                        WHEN EXISTS (SELECT 1 FROM holds WHERE envelope->'data'->>'state' = 'RECHECK_REQUIRED'
                            AND (m.envelope IS NULL OR (envelope->>'sequence')::bigint >= (m.envelope->>'sequence')::bigint))
                            THEN 'RECHECK_REQUIRED'
                        WHEN m.envelope IS NULL THEN 'NOT_RELEASED'
                        ELSE 'RELEASED'
                    END AS state,
                    (m.envelope->'data'->>'releaseId')::uuid AS release_id,
                    (m.envelope->'data'->>'releaseVersion')::bigint AS release_version,
                    (m.envelope->>'sequence')::bigint AS release_sequence,
                    m.value->>'sku' AS sku, (m.value->>'contentRevision')::bigint AS content_revision
                FROM target t LEFT JOIN syndication.recovery_cursor c ON c.family_id = t.family_id
                LEFT JOIN member m ON true
                """, (row, index) -> {
                    State state = State.valueOf(row.getString("state"));
                    var member = state == State.RELEASED
                            ? new ReleaseMember(row.getObject("release_id", UUID.class), row.getLong("release_version"),
                                    row.getLong("release_sequence"), row.getString("sku"), row.getLong("content_revision"))
                            : null;
                    return new View(row.getLong("cursor"), state, member);
                }, familyId, skuId);
    }
}
