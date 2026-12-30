package com.retail.pim.taxonomy.infrastructure.persistence;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresSchemaPublishAudit {
    private final JdbcTemplate jdbc;

    public PostgresSchemaPublishAudit(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(UUID categoryId, String issuer, String subject, String policy, long before, long after) {
        UUID decision = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO taxonomy.schema_publish_audit
                    (decision_id, category_id, actor_issuer, actor_subject, grant_policy_version,
                     expected_version, result_version)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, decision, categoryId, issuer, subject, policy, before, after);
        return decision;
    }
}
