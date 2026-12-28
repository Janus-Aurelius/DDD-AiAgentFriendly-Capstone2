package com.retail.pim.compliance.infrastructure.persistence;

import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Clearance;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresScopedHoldRepository implements ScopedHoldRepository {
    private final JdbcTemplate jdbc;

    public PostgresScopedHoldRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfAbsent(UUID id, Scope scope, String reason, UUID evidence, Actor actor) {
        return jdbc.update("""
                INSERT INTO compliance.scoped_hold
                    (hold_id, family_id, sku_id, lot, market, channel, reason,
                     placement_evidence, placed_issuer, placed_subject)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (hold_id) DO NOTHING
                """, id, scope.familyId(), scope.skuId(), scope.lot(), scope.market(), scope.channel(),
                reason, evidence, actor.issuer(), actor.subject()) == 1;
    }

    @Override
    public Optional<ScopedHold> lock(UUID id) {
        return jdbc.query("SELECT * FROM compliance.scoped_hold WHERE hold_id = ? FOR UPDATE",
                this::map, id).stream().findFirst();
    }

    @Override
    public ScopedHold clear(ScopedHold hold, UUID evidence, Actor actor) {
        return jdbc.queryForObject("""
                UPDATE compliance.scoped_hold
                SET version = version + 1, clearance_evidence = ?, cleared_issuer = ?,
                    cleared_subject = ?, cleared_at = clock_timestamp()
                WHERE hold_id = ? AND version = ? AND cleared_at IS NULL
                RETURNING *
                """, this::map, evidence, actor.issuer(), actor.subject(), hold.id(), hold.version());
    }

    @Override
    public List<HoldVersion> overlappingVersions(Scope scope) {
        return jdbc.query("""
                SELECT hold_id, version FROM compliance.scoped_hold
                WHERE family_id = ?
                  AND (sku_id IS NULL OR ?::uuid IS NULL OR sku_id = ?)
                  AND (market IS NULL OR ?::text IS NULL OR market = ?)
                  AND (channel IS NULL OR ?::text IS NULL OR channel = ?)
                ORDER BY hold_id
                """, (row, index) -> new HoldVersion(row.getObject(1, UUID.class), row.getLong(2)),
                scope.familyId(), scope.skuId(), scope.skuId(), scope.market(), scope.market(),
                scope.channel(), scope.channel());
    }

    @Override
    public boolean hasOverlap(Scope scope, boolean includeCleared) {
        // Without a trusted inventory map, any held lot withholds its SKU in scope.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM compliance.scoped_hold
                    WHERE family_id = ? AND (? OR cleared_at IS NULL)
                      AND (sku_id IS NULL OR ?::uuid IS NULL OR sku_id = ?)
                      AND (market IS NULL OR ?::text IS NULL OR market = ?)
                      AND (channel IS NULL OR ?::text IS NULL OR channel = ?)
                )
                """, Boolean.class, scope.familyId(), includeCleared, scope.skuId(), scope.skuId(),
                scope.market(), scope.market(), scope.channel(), scope.channel()));
    }

    private ScopedHold map(ResultSet rs, int rowNumber) throws SQLException {
        var clearedAt = rs.getTimestamp("cleared_at");
        Clearance clearance = clearedAt == null ? null
                : new Clearance(new Actor(rs.getString("cleared_issuer"), rs.getString("cleared_subject")),
                        rs.getObject("clearance_evidence", UUID.class), clearedAt.toInstant());
        return new ScopedHold(rs.getObject("hold_id", UUID.class),
                new Scope(rs.getObject("family_id", UUID.class), rs.getObject("sku_id", UUID.class),
                        rs.getString("lot"), rs.getString("market"), rs.getString("channel")),
                rs.getString("reason"), rs.getObject("placement_evidence", UUID.class),
                new Actor(rs.getString("placed_issuer"), rs.getString("placed_subject")),
                rs.getTimestamp("placed_at").toInstant(), rs.getLong("version"), clearance);
    }
}
