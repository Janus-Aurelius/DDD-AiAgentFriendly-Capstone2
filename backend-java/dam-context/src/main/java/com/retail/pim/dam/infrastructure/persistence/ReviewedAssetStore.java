package com.retail.pim.dam.infrastructure.persistence;

import com.retail.pim.dam.domain.model.ReviewedAssetRights.Notice;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Period;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Revision;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.RightsState;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Scope;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Terms;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Metadata-only rights history, with one stable licence identity per asset in the synthetic slice. */
public final class ReviewedAssetStore {
    private final JdbcTemplate jdbc;

    public ReviewedAssetStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> lock(UUID asset, boolean create) {
        if (create) {
            jdbc.update("""
                    INSERT INTO dam.reviewed_asset (id, licence_id) VALUES (?, ?) ON CONFLICT DO NOTHING
                    """, asset, UUID.randomUUID());
        }
        return jdbc.query("""
                SELECT licence_id FROM dam.reviewed_asset WHERE id = ? FOR UPDATE
                """, (row, index) -> row.getObject(1, UUID.class), asset).stream().findFirst();
    }

    public Optional<Revision> latest(UUID asset) {
        return jdbc.query("""
                SELECT revision.*, asset.licence_id
                FROM dam.reviewed_asset_revision revision JOIN dam.reviewed_asset asset ON asset.id = revision.asset_id
                WHERE revision.asset_id = ? ORDER BY revision.version DESC LIMIT 1
                """, ReviewedAssetStore::revision, asset).stream().findFirst();
    }

    public List<Revision> history(UUID asset) {
        return jdbc.query("""
                SELECT revision.*, asset.licence_id
                FROM dam.reviewed_asset_revision revision JOIN dam.reviewed_asset asset ON asset.id = revision.asset_id
                WHERE revision.asset_id = ? ORDER BY revision.version
                """, ReviewedAssetStore::revision, asset);
    }

    public void append(UUID asset, long version, Terms terms, String issuer, String subject) {
        jdbc.update("""
                INSERT INTO dam.reviewed_asset_revision (asset_id, version, title, provenance, holder_id, holder_name,
                    rights_state, purpose, market, channel, destination, valid_from, valid_until,
                    evidence_id, reviewer_issuer, reviewer_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, asset, version, terms.title(), terms.provenance(), terms.holderId(), terms.holderName(),
                terms.state().name(), terms.scope().purpose(), terms.scope().market(), terms.scope().channel(),
                terms.scope().destination(), terms.validity().from(), terms.validity().until(), terms.evidence(),
                issuer, subject);
    }

    public boolean stageNotice(Revision revision, Notice notice) {
        return jdbc.update("""
                INSERT INTO dam.reviewed_licence_notice (id, asset_id, version, kind, effective_at)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (asset_id, version, kind) DO NOTHING
                """, UUID.randomUUID(), revision.asset(), revision.version(), notice.name(),
                revision.terms().validity().until()) == 1;
    }

    private static Revision revision(ResultSet row, int index) throws SQLException {
        var scope = new Scope(row.getString("purpose"), row.getString("market"), row.getString("channel"),
                row.getString("destination"));
        var period = new Period(row.getObject("valid_from", OffsetDateTime.class),
                row.getObject("valid_until", OffsetDateTime.class));
        var terms = new Terms(row.getString("title"), row.getString("provenance"), row.getObject("holder_id", UUID.class),
                row.getString("holder_name"), RightsState.valueOf(row.getString("rights_state")), scope, period,
                row.getObject("evidence_id", UUID.class));
        return new Revision(row.getObject("asset_id", UUID.class), row.getObject("licence_id", UUID.class),
                row.getLong("version"), terms, row.getString("reviewer_issuer"), row.getString("reviewer_subject"),
                row.getObject("recorded_at", OffsetDateTime.class));
    }
}
