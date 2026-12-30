package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

final class GoldForecastFixture {
    private static final ObjectMapper JSON = new ObjectMapper();

    interface Replay {
        void run() throws Exception;
    }

    static void verify(JdbcTemplate database, UUID family, List<UUID> skus, Replay replay) throws Exception {
        var input = JSON.createObjectNode();
        var members = input.putArray("members");
        var observations = input.putArray("commercial");
        var start = database.queryForObject("SELECT max(ingested_at) FROM bronze.receipt",
                java.time.OffsetDateTime.class).toInstant().plusSeconds(1).truncatedTo(ChronoUnit.MILLIS);
        for (int sku = 0; sku < skus.size(); sku++) {
            var id = skus.get(sku).toString();
            members.addObject().put("familyId", family.toString()).put("skuId", id);
            for (int day = 0; day < 24; day++) {
                var effective = start.plus(day, ChronoUnit.DAYS);
                var recorded = day == 13 ? start.plus(24, ChronoUnit.DAYS) : effective;
                observations.addObject().put("skuId", id).put("id", id + "-" + day)
                        .put("effectiveAt", timestamp(effective)).put("recordedAt", timestamp(recorded))
                        .put("units", 40 + sku * 15 + day % 7).put("stockout", false);
            }
        }
        var cutoff = start.plus(22, ChronoUnit.DAYS);
        input.put("cutoff", timestamp(cutoff));
        database.execute(Files.readString(Path.of(System.getProperty("pim.analytics.gold")).resolveSibling("gold.sql")));

        var initial = rebuild(database, input);
        assertThat(initial.path("forecasts").size()).isEqualTo(2);
        assertThat(initial.at("/training/samples").size()).isGreaterThan(10);
        assertThat(initial.at("/training/samples").toString()).doesNotContain(skus.get(0) + "-13");
        int models = initial.has("shadow") ? 3 : 2;
        assertThat(initial.at("/seasonal/training/modelVersion").asText()).isEqualTo("seasonal-naive-1d-v1");
        for (var forecast : initial.at("/seasonal/forecasts")) {
            int skuIndex = skus.indexOf(UUID.fromString(forecast.path("skuId").asText()));
            assertThat(skuIndex).isNotNegative();
            assertThat(forecast.path("units").asInt()).isEqualTo(42 + 15 * skuIndex);
        }
        if (System.getenv("PIM_RIDGE_PYTHON") != null) assertThat(models).isEqualTo(3);
        persist(database, initial);
        replay.run();
        var repeated = rebuild(database, input);
        assertThat(repeated).isEqualTo(initial);
        persist(database, repeated);
        assertThat(database.queryForObject("SELECT count(*) FROM gold.forecast", Long.class)).isEqualTo(2L * models);

        input.put("cutoff", timestamp(start.plus(24, ChronoUnit.DAYS)));
        var later = rebuild(database, input);
        assertThat(later.path("trainingVersion")).isNotEqualTo(initial.path("trainingVersion"));
        assertThat(later.at("/training/samples").toString()).contains(skus.get(0) + "-13");
        persist(database, later);
        assertThat(database.queryForObject("SELECT count(*) FROM gold.forecast", Long.class)).isEqualTo(4L * models);
        verifyRead(database, family, initial);
        verifyRead(database, family, initial.path("seasonal"));
        if (models == 3) {
            var candidate = initial.path("shadow");
            assertThat(candidate.path("trainingVersion")).isNotEqualTo(initial.path("trainingVersion"));
            assertThat(candidate.at("/training/samples")).isEqualTo(initial.at("/training/samples"));
            for (int i = 0; i < skus.size(); i++) {
                var reference = initial.path("forecasts").get(i);
                var shadow = candidate.path("forecasts").get(i);
                var comparable = ((com.fasterxml.jackson.databind.node.ObjectNode) shadow).deepCopy();
                for (String key : List.of("modelVersion", "trainingVersion", "version", "units")) {
                    comparable.set(key, reference.path(key));
                }
                assertThat((JsonNode) comparable).isEqualTo(reference);
            }
            verifyRead(database, family, candidate);
        }
        System.out.printf("ANL004 boundedSkus=%d samples=%d replayReceipts=%d persistedForecasts=%d models=%d%n",
                skus.size(), initial.at("/training/samples").size(),
                database.queryForObject("SELECT count(*) FROM bronze.receipt", Long.class), 4 * models, models);
    }

    private static void verifyRead(JdbcTemplate database, UUID family, JsonNode result) throws Exception {
        for (var artifact : result.path("forecasts")) {
            assertThat(artifact.path("receipts").size()).isEqualTo(1);
            assertThat(artifact.path("trainingVersion")).isEqualTo(result.path("trainingVersion"));
            var stored = database.queryForObject("SELECT gold.read_forecast(?, ?, ?)::text", String.class,
                    family, UUID.fromString(artifact.path("skuId").asText()), artifact.path("version").asText());
            assertThat(database.queryForObject("SELECT gold.read_forecast(?, ?, ?)::text", String.class,
                    family, UUID.randomUUID(), artifact.path("version").asText())).isNull();
            assertThat(JSON.readTree(stored)).isEqualTo(artifact);
        }
    }

    static void persist(JdbcTemplate database, JsonNode result) {
        new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(database.getDataSource()))
                .executeWithoutResult(status -> {
                    saveModel(database, result);
                    saveModel(database, result.path("seasonal"));
                    if (result.has("shadow")) saveModel(database, result.path("shadow"));
                });
    }

    private static void saveModel(JdbcTemplate database, JsonNode result) {
        database.update("INSERT INTO gold.training VALUES (?, ?::jsonb) ON CONFLICT DO NOTHING",
                            result.path("trainingVersion").asText(), result.path("training").toString());
        for (var artifact : result.path("forecasts")) {
            database.update("INSERT INTO gold.forecast VALUES (?, ?, ?, ?, ?::jsonb) ON CONFLICT DO NOTHING",
                    artifact.path("version").asText(), result.path("trainingVersion").asText(),
                    UUID.fromString(artifact.path("familyId").asText()),
                    UUID.fromString(artifact.path("skuId").asText()), artifact.toString());
        }
    }

    static JsonNode rebuild(JdbcTemplate database, com.fasterxml.jackson.databind.node.ObjectNode input)
            throws Exception {
        var receipts = input.putArray("receipts");
        database.query("""
                SELECT topic, partition_id, broker_offset, ingested_at, source_value, rejection
                FROM bronze.receipt ORDER BY broker_offset
                """, row -> {
            receipts.addObject().put("topic", row.getString(1)).put("partition", row.getInt(2))
                    .put("offset", row.getLong(3)).put("ingestedAt", timestamp(row.getTimestamp(4).toInstant()))
                    .put("envelope", new String(row.getBytes(5), StandardCharsets.UTF_8))
                    .put("rejection", row.getString(6));
        });
        var process = new ProcessBuilder("node", System.getProperty("pim.analytics.gold"), "--gold-stdin")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stdin = process.getOutputStream()) {
            JSON.writeValue(stdin, input);
        }
        var output = process.getInputStream().readAllBytes();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
        return JSON.readTree(output);
    }

    private static String timestamp(Instant instant) {
        return new java.time.format.DateTimeFormatterBuilder().appendInstant(9).toFormatter().format(instant);
    }
}
