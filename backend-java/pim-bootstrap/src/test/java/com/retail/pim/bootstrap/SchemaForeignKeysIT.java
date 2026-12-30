package com.retail.pim.bootstrap;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaForeignKeysIT {
    @Test
    void freshSchemaKeepsForeignKeysWithinTheirOwningContext() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("05-catalog-draft-audit.sql");
            database.applyScript("06-scoped-compliance-holds.sql");
            database.applyScript("07-scoped-policy-assessment.sql");
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("09-release-eligibility-evidence.sql");
            database.applyScript("10-catalog-release-history.sql");
            database.applyScript("11-catalog-draft-edit-audit.sql");
            database.applyScript("12-catalog-proposal-submissions.sql");
            database.applyScript("13-catalog-proposal-review.sql");
            database.applyScript("14-catalog-evidence-read-failure.sql");
            database.applyScript("15-taxonomy-schema-admin-audit.sql");
            database.applyScript("17-catalog-proposal-confidence.sql");
            database.applyScript("18-catalog-proposal-review-fields.sql");
            database.applyScript("19-catalog-supplier-intake.sql");
            database.applyScript("20-catalog-proposal-promotion.sql");
            database.applyScript("21-catalog-recovery-outbox.sql");
            database.applyScript("22-catalog-recovery-relay.sql");
            database.applyScript("23-syndication-recovery-inbox.sql");
            database.applyScript("24-syndication-recovery-rebuild.sql");
            assertThat(foreignKeys(database)).isEmpty();

            database.execute("""
                    CREATE TABLE syndication.foreign_key_fixture (
                        product_id UUID REFERENCES catalog.product_family(id)
                    )
                    """);
            assertThat(foreignKeys(database))
                    .containsExactlyEntriesOf(Map.of("syndication.foreign_key_fixture", "catalog.product_family"));
        }
    }

    private static Map<String, String> foreignKeys(PostgresTestDatabase database) throws SQLException {
        try (var connection = database.dataSource().getConnection();
             var query = connection.prepareStatement("""
                     SELECT source_schema.nspname || '.' || source.relname,
                            target_schema.nspname || '.' || target.relname
                     FROM pg_constraint fk
                     JOIN pg_class source ON source.oid = fk.conrelid
                     JOIN pg_class target ON target.oid = fk.confrelid
                     JOIN pg_namespace source_schema ON source_schema.oid = source.relnamespace
                     JOIN pg_namespace target_schema ON target_schema.oid = target.relnamespace
                     WHERE fk.contype = 'f'
                       AND source_schema.nspname IN ('catalog','taxonomy','compliance','syndication','localization','dam')
                       AND source.relnamespace <> target.relnamespace
                     """);
             var rows = query.executeQuery()) {
            var references = new LinkedHashMap<String, String>();
            while (rows.next()) {
                references.put(rows.getString(1), rows.getString(2));
            }
            return references;
        }
    }
}
