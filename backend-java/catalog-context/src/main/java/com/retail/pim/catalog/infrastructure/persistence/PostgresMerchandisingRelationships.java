package com.retail.pim.catalog.infrastructure.persistence;

import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Key;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Revision;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.State;
import com.retail.pim.shared.exceptions.DomainException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Used only by explicit lab assembly. Mutations require one surrounding transaction. */
public final class PostgresMerchandisingRelationships {
    private final JdbcTemplate jdbc;

    public PostgresMerchandisingRelationships(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID lockOrCreate(Key key, boolean create) {
        if (create) {
            jdbc.update("""
                    INSERT INTO catalog.merchandising_relation (id, source_sku, target_sku, kind)
                    VALUES (?, ?, ?, ?) ON CONFLICT (source_sku, target_sku, kind) DO NOTHING
                    """, UUID.randomUUID(), key.source(), key.target(), key.kind().name());
        }
        return jdbc.query("""
                SELECT id FROM catalog.merchandising_relation
                WHERE source_sku = ? AND target_sku = ? AND kind = ? FOR UPDATE
                """, (row, n) -> row.getObject(1, UUID.class), key.source(), key.target(), key.kind().name())
                .stream().findFirst().orElseThrow(() -> new DomainException("Relationship unavailable"));
    }

    public Optional<Revision> latest(UUID relation) {
        return jdbc.query("""
                SELECT * FROM catalog.merchandising_revision WHERE relation_id = ?
                ORDER BY version DESC LIMIT 1
                """, PostgresMerchandisingRelationships::revision, relation).stream().findFirst();
    }

    public List<Revision> history(Key key) {
        return jdbc.query("""
                SELECT revision.* FROM catalog.merchandising_revision revision
                JOIN catalog.merchandising_relation relation ON revision.relation_id = relation.id
                WHERE relation.source_sku = ? AND relation.target_sku = ? AND relation.kind = ?
                ORDER BY revision.version
                """, PostgresMerchandisingRelationships::revision, key.source(), key.target(), key.kind().name());
    }

    public Optional<Revision> published(Key key) {
        return jdbc.query("""
                SELECT revision.* FROM catalog.merchandising_revision revision
                JOIN catalog.merchandising_relation relation ON revision.relation_id = relation.id
                WHERE relation.source_sku = ? AND relation.target_sku = ? AND relation.kind = ?
                  AND revision.state IN ('APPROVED', 'WITHDRAWN')
                ORDER BY revision.version DESC LIMIT 1
                """, PostgresMerchandisingRelationships::revision, key.source(), key.target(), key.kind().name())
                .stream().findFirst().filter(revision -> revision.state() == State.APPROVED);
    }

    public void append(UUID id, long version, State state, UUID evidence, String rationale, String issuer, String subject) {
        jdbc.update("""
                INSERT INTO catalog.merchandising_revision
                    (relation_id, version, state, evidence_id, rationale, actor_issuer, actor_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, version, state.name(), evidence, rationale, issuer, subject);
    }

    private static Revision revision(ResultSet row, int index) throws SQLException {
        return new Revision(row.getLong("version"), State.valueOf(row.getString("state")),
                row.getObject("evidence_id", UUID.class), row.getString("rationale"),
                row.getString("actor_issuer"), row.getString("actor_subject"),
                row.getObject("recorded_at", OffsetDateTime.class).toInstant());
    }
}
