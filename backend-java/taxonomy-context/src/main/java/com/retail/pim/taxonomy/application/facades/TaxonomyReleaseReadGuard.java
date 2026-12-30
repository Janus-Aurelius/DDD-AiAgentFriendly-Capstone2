package com.retail.pim.taxonomy.application.facades;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Holds the policy and ancestry inputs stable during an isolated release transaction. */
@Component
public class TaxonomyReleaseReadGuard {
    private final JdbcTemplate jdbc;

    public TaxonomyReleaseReadGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void pinCurrentPolicy() {
        // Readers can share the lock. Taxonomy writes serialize with the release commit.
        jdbc.execute("LOCK TABLE taxonomy.category_node, taxonomy.category_closure, taxonomy.compliance_rule, taxonomy.category_schema_version IN SHARE MODE");
    }
}
