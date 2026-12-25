package com.retail.pim.bootstrap;

import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import com.retail.pim.taxonomy.infrastructure.persistence.PostgresComplianceRuleRepository;
import org.hibernate.tool.schema.spi.SchemaManagementException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresSchemaValidationIT {

    @Test
    void cleanInstallValidatesAndReadsPersistedRules() throws SQLException, IOException {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var repository = application.getBean(ComplianceRuleRepository.class);

                assertThat(repository).isInstanceOf(PostgresComplianceRuleRepository.class);
                assertThat(repository.findById("RULE_ELEC_VOLTAGE_EU")).hasValueSatisfying(rule -> {
                    assertThat(rule.getScopes().matches("electronics", "EU", "ALL")).isTrue();
                    assertThat(rule.getScopes().matches("electronics", "US", "ALL")).isFalse();
                });
            }
        }
    }

    @Test
    void lifecycleSchemaPreservesCategoryFromEarlierScripts() throws SQLException, IOException {
        try (var database = PostgresTestDatabase.create()) {
            database.installBaseSchema();
            database.execute("""
                    INSERT INTO taxonomy.category_node (id, code, name)
                    VALUES ('9e5b40a3-6a87-4d4b-86d5-42010ffa9c5e', 'FIXTURE_CATEGORY', 'Fixture category')
                    """);
            database.applyScript(PostgresTestDatabase.LIFECYCLE_SCHEMA);
            try (var application = database.startApplication()) {
                var repository = application.getBean(CategoryRepository.class);

                assertThat(repository.findByCode("FIXTURE_CATEGORY")).hasValueSatisfying(category -> {
                    assertThat(category.getId()).isEqualTo(UUID.fromString("9e5b40a3-6a87-4d4b-86d5-42010ffa9c5e"));
                    assertThat(category.getName()).isEqualTo("Fixture category");
                });
            }
        }
    }

    @Test
    void hibernateRejectsInstalledSchemaWithMissingMappedColumn() throws SQLException, IOException {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.execute("ALTER TABLE taxonomy.compliance_rule DROP COLUMN error_message");

            assertThatThrownBy(() -> {
                try (var application = database.startApplication()) {
                    throw new AssertionError("Application started with an invalid PostgreSQL schema");
                }
            }).hasRootCauseInstanceOf(SchemaManagementException.class)
              .hasStackTraceContaining("Schema-validation: missing column [error_message] in table [taxonomy.compliance_rule]");
        }
    }
}
