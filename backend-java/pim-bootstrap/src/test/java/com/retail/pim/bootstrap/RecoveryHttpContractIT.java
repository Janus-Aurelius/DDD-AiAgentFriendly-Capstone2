package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import static org.assertj.core.api.Assertions.assertThat;

class RecoveryHttpContractIT {
    private static final Set<String> OPERATIONS = Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Test
    void matchesReadinessAndKeepsDocumentedBusinessOperationsUnavailable() throws Exception {
        try (var database = PostgresTestDatabase.create();
             var app = new SpringApplicationBuilder(PimApplication.class)
                     .initializers(context -> TestPropertyValues.of(
                             "spring.datasource.url=" + database.dataSource().getURL(),
                             "spring.datasource.username=" + database.dataSource().getUser(),
                             "spring.datasource.password=" + database.dataSource().getPassword(),
                             "spring.datasource.hikari.connection-timeout=750")
                             .applyTo(context))
                     .run("--spring.profiles.active=prod", "--server.port=0", "--server.address=0.0.0.0",
                             "--pim.agent.read-enabled=true")) {
            var server = (ServletWebServerApplicationContext) app;
            URI base = URI.create("http://127.0.0.1:" + server.getWebServer().getPort());
            JsonNode recovery = specification("recovery");
            assertThat(recovery.path("x-pim-recovery-availability").asText()).isEqualTo("enabled-loopback");
            assertThat(recovery.path("paths").properties().stream().map(Map.Entry::getKey)).containsExactly("/health");
            assertThat(app.getBean(RequestMappingHandlerMapping.class).getHandlerMethods().keySet())
                    .flatExtracting(mapping -> mapping.getPatternValues())
                    .containsExactlyInAnyOrder("/health", "/error", "/error");

            JsonNode responses = recovery.path("paths").path("/health").path("get").path("responses");
            assertReadiness(base, 200, responses);
            var pool = app.getBean(HikariDataSource.class);
            allowConnections(database, false);
            try {
                pool.getHikariPoolMXBean().softEvictConnections();
                assertReadiness(base, 503, responses);
            } finally {
                allowConnections(database, true);
            }

            for (String name : List.of("catalog", "compliance", "dam", "localization", "syndication", "taxonomy")) {
                JsonNode spec = specification(name);
                assertThat(spec.path("x-pim-recovery-availability").asText()).as(name).isEqualTo("gated");
                assertThat(spec.path("paths").isObject()).as(name).isTrue();
                for (var route : spec.path("paths").properties()) {
                    String sample = route.getKey().replaceAll("\\{[^}]+}", "sample");
                    for (var operation : route.getValue().properties()) {
                        if (OPERATIONS.contains(operation.getKey())) {
                            var response = request(base, sample, operation.getKey().toUpperCase(java.util.Locale.ROOT));
                            assertThat(response.statusCode()).as("%s %s", operation.getKey(), route.getKey()).isEqualTo(404);
                        }
                    }
                }
            }
        }
    }

    private JsonNode specification(String name) throws IOException {
        try (var stream = new ClassPathResource("openapi-fixtures/" + name + "-api.yaml").getInputStream()) {
            Object spec = new Yaml(new SafeConstructor(new LoaderOptions())).load(stream);
            return json.valueToTree(spec);
        }
    }

    private void assertReadiness(URI base, int status, JsonNode responses) throws Exception {
        var response = request(base, "/health", "GET");
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        JsonNode example = responses.path(Integer.toString(status)).path("content").path("application/json").path("example");
        assertThat(example.isObject()).isTrue();
        assertThat(json.readTree(response.body())).isEqualTo(example);
    }

    private HttpResponse<String> request(URI base, String path, String operation) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5))
                .method(operation, HttpRequest.BodyPublishers.noBody()).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void allowConnections(PostgresTestDatabase database, boolean allowed) throws SQLException {
        // The fixture generates the database name and owns its entire lifecycle.
        try (var connection = database.maintenance().getConnection(); var statement = connection.createStatement()) {
            statement.execute("ALTER DATABASE " + database.name() + " ALLOW_CONNECTIONS " + allowed);
        }
    }
}
