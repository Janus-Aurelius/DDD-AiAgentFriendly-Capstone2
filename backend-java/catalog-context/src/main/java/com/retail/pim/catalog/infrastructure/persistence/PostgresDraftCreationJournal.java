package com.retail.pim.catalog.infrastructure.persistence;

import com.retail.pim.catalog.application.services.AuditedDraftCreation.Decision;
import com.retail.pim.catalog.application.services.AuditedDraftCreation.Journal;
import com.retail.pim.catalog.application.services.AuditedDraftCreation.EditDecision;
import org.springframework.jdbc.core.JdbcTemplate;

public class PostgresDraftCreationJournal implements Journal {
    private final JdbcTemplate jdbc;

    public PostgresDraftCreationJournal(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(Decision decision) {
        jdbc.update("""
                INSERT INTO catalog.draft_creation_audit
                    (decision_id, actor_issuer, actor_subject, actor_type, family_id,
                     category_id, policy_version, result_version)
                VALUES (?, ?, ?, 'HUMAN', ?, ?, ?, ?)
                """, decision.id(), decision.issuer(), decision.subject(), decision.familyId(),
                decision.categoryId(), decision.policyVersion(), decision.resultVersion());
    }

    @Override
    public void record(EditDecision decision) {
        jdbc.update("""
                INSERT INTO catalog.draft_edit_audit
                    (decision_id, actor_issuer, actor_subject, actor_type, family_id,
                     category_id, policy_version, expected_version, result_version)
                VALUES (?, ?, ?, 'HUMAN', ?, ?, ?, ?, ?)
                """, decision.id(), decision.issuer(), decision.subject(), decision.familyId(),
                decision.categoryId(), decision.policyVersion(), decision.expectedVersion(), decision.resultVersion());
    }
}
