package com.retail.pim.bootstrap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * Verifies that infra/db-init SQL scripts pass Hibernate ddl-auto=validate on PostgreSQL.
 */
@SpringBootTest(classes = PimApplication.class)
@Testcontainers(disabledWithoutDocker = true)
class PostgresSchemaValidationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("pim_db")
            .withUsername("pim_user")
            .withPassword("pim_password");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        initSchemasAndTables();
        registry.add("spring.profiles.active", () -> "prod");
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
    }

    private static void initSchemasAndTables() {
        Path dbInitDir = Path.of("..", "infra", "db-init").toAbsolutePath().normalize();
        if (!Files.exists(dbInitDir)) {
            dbInitDir = Path.of("infra", "db-init").toAbsolutePath().normalize();
        }
        try (Connection conn = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement stmt = conn.createStatement()) {
            for (String file : new String[]{"01-create-schemas.sql", "02-enable-jsonb.sql", "03-lifecycle-resilience.sql"}) {
                String sql = Files.readString(dbInitDir.resolve(file));
                stmt.execute(sql);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize PostgreSQL schema scripts", e);
        }
    }

    @Test
    @DisplayName("PostgreSQL db-init scripts should pass Hibernate ddl-auto=validate")
    void postgresSchemaValidatesCleanly() {
        // Context startup with ddl-auto=validate is the assertion
    }
}
