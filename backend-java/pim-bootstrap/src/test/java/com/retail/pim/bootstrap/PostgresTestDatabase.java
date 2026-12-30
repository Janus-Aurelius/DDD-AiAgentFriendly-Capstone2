package com.retail.pim.bootstrap;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.config.TaskManagementConfigUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

record PostgresTestDatabase(String name, PGSimpleDataSource maintenance, PGSimpleDataSource dataSource)
        implements AutoCloseable {

    static final String LIFECYCLE_SCHEMA = "03-lifecycle-resilience.sql";

    ConfigurableApplicationContext startApplication() {
        return startApplication(context -> {});
    }

    ConfigurableApplicationContext startApplication(ApplicationContextInitializer<ConfigurableApplicationContext> fixture) {
        return new SpringApplicationBuilder(PimTestConfiguration.class)
                .web(WebApplicationType.NONE)
                .initializers(context -> {
                    TestPropertyValues.of(Map.of(
                            "spring.datasource.url", dataSource.getURL(),
                            "spring.datasource.username", dataSource.getUser(),
                            "spring.datasource.password", dataSource.getPassword()
                    )).applyTo(context);
                    // Keep the test focused on committed state without invoking scheduled publishers.
                    context.addBeanFactoryPostProcessor(factory ->
                            ((BeanDefinitionRegistry) factory).removeBeanDefinition(
                                    TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME));
                })
                .initializers(fixture)
                .run("--spring.profiles.active=prod",
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.kafka.listener.auto-startup=false",
                        "--kafka.compliance.listener.enabled=false",
                        "--spring.autoconfigure.exclude="
                                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                                + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration");
    }

    static PostgresTestDatabase create() throws SQLException {
        var maintenance = new PGSimpleDataSource();
        maintenance.setURL(requiredEnvironment("PIM_TEST_POSTGRES_URL"));
        maintenance.setUser(requiredEnvironment("PIM_TEST_POSTGRES_USER"));
        maintenance.setPassword(requiredEnvironment("PIM_TEST_POSTGRES_PASSWORD"));
        maintenance.setConnectTimeout(5);

        // Restrict DDL to a new database named solely by this test.
        String name = "pim_it_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = new PGSimpleDataSource();
        dataSource.setURL(maintenance.getURL());
        dataSource.setDatabaseName(name);
        dataSource.setUser(maintenance.getUser());
        dataSource.setPassword(maintenance.getPassword());
        try (var connection = maintenance.getConnection(); var statement = connection.createStatement()) {
            assertThat(connection.getMetaData().getDatabaseMajorVersion()).as("PostgreSQL major version").isEqualTo(16);
            statement.execute("CREATE DATABASE " + name + " TEMPLATE template0");
        }
        return new PostgresTestDatabase(name, maintenance, dataSource);
    }

    void installSchema() throws SQLException, IOException {
        installBaseSchema();
        applyScript(LIFECYCLE_SCHEMA);
        applyScript("04-optional-commercial-observations.sql");
        applyScript("16-pim-command-failures.sql");
    }

    void installBaseSchema() throws SQLException, IOException {
        applyScript("01-create-schemas.sql");
        applyScript("02-enable-jsonb.sql");
    }

    void applyScript(String script) throws SQLException, IOException {
        var resource = new ClassPathResource("postgres-fixtures/" + script);
        execute(resource.getContentAsString(StandardCharsets.UTF_8));
    }

    void execute(String sql) throws SQLException {
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @Override
    public void close() throws SQLException {
        try (var connection = maintenance.getConnection(); var statement = connection.createStatement()) {
            statement.execute("DROP DATABASE " + name);
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required by the postgresql-it profile");
        }
        return value;
    }
}
