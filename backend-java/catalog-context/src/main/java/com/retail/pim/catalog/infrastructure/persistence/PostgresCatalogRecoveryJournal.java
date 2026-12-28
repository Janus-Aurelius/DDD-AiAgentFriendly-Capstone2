package com.retail.pim.catalog.infrastructure.persistence;

import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresCatalogRecoveryJournal implements CatalogRecoveryJournal {
    private final JdbcTemplate jdbc;

    public PostgresCatalogRecoveryJournal(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long currentSequence(UUID familyId) {
        return jdbc.queryForList("""
                SELECT last_sequence FROM catalog.recovery_fact_counter WHERE family_id = ? FOR SHARE
                """, Long.class, familyId).stream().findFirst().orElse(0L);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public History capture(UUID familyId) {
        long head = currentSequence(familyId);
        var entries = jdbc.query("""
                SELECT event_id, sequence, envelope::text FROM catalog.recovery_fact_outbox
                WHERE family_id = ? AND sequence <= ? ORDER BY sequence
                """, (row, index) -> new Entry(row.getObject(1, UUID.class), row.getLong(2), row.getString(3)),
                familyId, head);
        return new History(head, entries);
    }
}
