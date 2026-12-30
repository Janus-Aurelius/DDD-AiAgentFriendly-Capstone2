package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability;
import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.common.TopicPartition;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class AnalyticsConvergenceFixture implements AutoCloseable {
    private static final String ISSUER = "https://analytics.example.invalid";
    private final PostgresTestDatabase sink;
    private final JourneyIdentityFixture issuer;
    private final PimJwtIdentity identity;
    private Instant cutoff;
    private JsonNode historical;
    private String governedForecastVersion;
    private Instant governedPublishedAt;

    AnalyticsConvergenceFixture() throws Exception {
        sink = PostgresTestDatabase.create();
        try {
            sink.execute(new ClassPathResource("bronze/receipts.sql").getContentAsString(StandardCharsets.UTF_8));
            identity = new PimJwtIdentity(ISSUER, "pim", Map.of("analytics", PimJwtIdentity.ActorType.MACHINE));
            issuer = new JourneyIdentityFixture(identity, ISSUER);
        } catch (Exception failure) {
            sink.close();
            throw failure;
        }
    }

    void capture(Map<String, Object> connection, TopicPartition partition, long expected) throws Exception {
        try (var bronze = new BronzeLabConsumer(sink.dataSource(), connection, partition.topic());
             var admin = Admin.create(connection)) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            long position = 0;
            while (position < expected && System.nanoTime() < deadline) {
                bronze.poll(Duration.ofMillis(250));
                var offset = admin.listConsumerGroupOffsets(BronzeLabConsumer.GROUP)
                        .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS).get(partition);
                position = offset == null ? 0 : offset.offset();
            }
            assertThat(position).isEqualTo(expected);
        }
    }

    void beforeHold(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target, UUID release)
            throws Exception {
        cutoff = new JdbcTemplate(sink.dataSource()).queryForObject("SELECT clock_timestamp()",
                java.time.OffsetDateTime.class).toInstant();
        var authorized = "Bearer " + issuer.token("analytics", "bronze-reader");
        var unauthorized = "Bearer " + issuer.token("analytics", "other-reader");
        assertThatThrownBy(() -> eligibility(availability, target, unauthorized))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(eligibility(availability, new RecoverySkuAvailability.Target(target.familyId(), UUID.randomUUID()),
                authorized)).isEqualTo("UNAVAILABLE");
        historical = evaluate(target, eligibility(availability, target, authorized));
        assertThat(historical.at("/silver/releaseId").asText()).isEqualTo(release.toString());
        assertThat(historical.at("/silver/receipts").size()).isEqualTo(4);
        assertThat(historical.at("/scenarios/1/status").asText()).isEqualTo("EVALUATED");
        if (System.getProperty("pim.analytics.gold") != null) saveGovernedForecast(availability, target, authorized);
    }

    void afterHold(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target) throws Exception {
        var current = eligibility(availability, target, "Bearer " + issuer.token("analytics", "bronze-reader"));
        var result = evaluate(target, current);
        assertThat(result.path("gold")).isEqualTo(historical.path("gold"));
        assertThat(result.path("silver")).isEqualTo(historical.path("silver"));
        assertThat(result.at("/scenarios/1/status").asText()).isEqualTo("BLOCKED");
        assertThat(result.at("/scenarios/1/reason").asText()).isEqualTo("ELIGIBILITY_UNAVAILABLE");
        if (governedForecastVersion != null) {
            var scenario = governedScenario(target, current).at("/scenarios/1");
            assertThat(scenario.path("status").asText()).isEqualTo("BLOCKED");
            assertThat(scenario.path("forecastVersion").asText()).isEqualTo(governedForecastVersion);
            assertThat(scenario.has("expectedFulfilledUnits")).isFalse();
        }
    }

    void verifyLaterCutoff(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target) throws Exception {
        var later = new JdbcTemplate(sink.dataSource()).queryForObject("SELECT clock_timestamp()",
                java.time.OffsetDateTime.class).toInstant();
        var result = evaluate(target, eligibility(availability, target,
                "Bearer " + issuer.token("analytics", "bronze-reader")), later);
        assertThat(result.at("/silver/historicallyEligible").asBoolean()).isFalse();
        assertThat(result.at("/silver/receipts").size()).isEqualTo(5);
        assertThat(result.at("/scenarios/1/status").asText()).isEqualTo("BLOCKED");
        assertThat(historical.at("/silver/historicallyEligible").asBoolean()).isTrue();
    }

    private void saveGovernedForecast(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target,
                                      String bearer) throws Exception {
        var database = new JdbcTemplate(sink.dataSource());
        var goldScript = java.nio.file.Path.of(System.getProperty("pim.analytics.gold"));
        database.execute(java.nio.file.Files.readString(goldScript.resolveSibling("gold.sql")));
        var input = new ObjectMapper().createObjectNode();
        // Commercial history advances on a synthetic clock, with the actual Bronze release as its anchor.
        var start = cutoff.truncatedTo(java.time.temporal.ChronoUnit.MILLIS).plusSeconds(1);
        input.put("cutoff", timestamp(start.plus(Duration.ofDays(18))));
        input.putArray("members").addObject().put("familyId", target.familyId().toString())
                .put("skuId", target.skuId().toString());
        var observations = input.putArray("commercial");
        for (int day = 0; day <= 18; day++) {
            var dated = timestamp(start.plus(Duration.ofDays(day)));
            observations.addObject().put("skuId", target.skuId().toString()).put("id", "gold-" + day)
                    .put("effectiveAt", dated).put("recordedAt", dated).put("units", 90 + day % 7)
                    .put("stockout", false);
        }
        var result = GoldForecastFixture.rebuild(database, input);
        GoldForecastFixture.persist(database, result);
        var selected = result.has("shadow") ? result.path("shadow") : result;
        governedForecastVersion = selected.at("/forecasts/0/version").asText();
        governedPublishedAt = Instant.now();
        var scenario = governedScenario(target, eligibility(availability, target, bearer)).at("/scenarios/1");
        assertThat(scenario.path("status").asText()).isEqualTo("EVALUATED");
        assertThat(scenario.path("forecastVersion").asText()).isEqualTo(governedForecastVersion);
        assertThat(scenario.path("operationalRounding").asText()).isEqualTo("FLOOR_EACH_SUPPLY_CAPPED_PLAN");
        assertThat(scenario.path("expectedFulfilledUnits").asDouble())
                .isGreaterThan(scenario.path("operationalCampaignUnits").asDouble());
    }

    private JsonNode readGovernedForecast(RecoverySkuAvailability.Target target) throws Exception {
        var database = new JdbcTemplate(sink.dataSource());
        var payload = database.queryForObject("SELECT gold.read_forecast(?, ?, ?)::text", String.class,
                target.familyId(), target.skuId(), governedForecastVersion);
        return new ObjectMapper().readTree(payload);
    }

    private JsonNode governedScenario(RecoverySkuAvailability.Target target, String current) throws Exception {
        return governedScenario(target, current, null);
    }

    private JsonNode governedScenario(RecoverySkuAvailability.Target target, String current, JsonNode budgets) throws Exception {
        var json = new ObjectMapper();
        var input = json.createObjectNode();
        input.set("forecast", readGovernedForecast(target));
        if (budgets != null) input.set("budgetsMinor", budgets);
        input.putObject("authority").put("familyId", target.familyId().toString())
                .put("skuId", target.skuId().toString()).put("eligibility", current)
                .put("market", "VN").put("channel", "ONLINE");
        var script = java.nio.file.Path.of(System.getProperty("pim.analytics.gold")).resolveSibling("gold-scenario.mjs");
        var child = new ProcessBuilder("node", script.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stdin = child.getOutputStream()) {
            json.writeValue(stdin, input);
        }
        var output = child.getInputStream().readAllBytes();
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isZero();
        return json.readTree(output);
    }

    void verifyExternal(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target, boolean eligible)
            throws Exception {
        String command = System.getProperty("pim.analytics.external");
        if (command == null) return;
        String bearer = "Bearer " + issuer.token("analytics", "bronze-reader");
        verifyExternalAt(command, bearer, availability, target, eligible, governedPublishedAt);
        if (eligible && Boolean.getBoolean("pim.analytics.semanticStale")) {
            verifyExternalAt(command, bearer, availability, target, true, governedPublishedAt.minus(Duration.ofDays(2)));
        }
    }

    private void verifyExternalAt(String command, String bearer, RecoverySkuAvailability availability,
                                  RecoverySkuAvailability.Target target, boolean eligible, Instant publishedAt) throws Exception {
        GovernedAnalyticsLoopback.verify(command, bearer, governedForecastVersion, eligible, publishedAt,
                token -> eligibility(availability, target, token), () -> {
                    try {
                        return readGovernedForecast(target);
                    } catch (Exception failure) {
                        throw new IllegalStateException("Gold query failed", failure);
                    }
                }, (current, budgets) -> governedScenario(target, current, budgets));
    }

    private record AnalyticsRun(int ingested, int rebuilds, double elapsedMs, long cpuMicros, long residentBytes) {}

    void compareLoad(org.springframework.context.ApplicationContext app, RecoverySkuAvailability availability,
                     RecoverySkuAvailability.Target target, Map<String, Object> connection, TopicPartition partition)
            throws Exception {
        var relay = app.getBean(com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay.class);
        var outbox = app.getBean(com.retail.pim.catalog.application.facades.CatalogRecoveryFacts.class);
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                app.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var jdbc = app.getBean(JdbcTemplate.class);
        String bearer = "Bearer " + issuer.token("analytics", "bronze-reader");

        try (var admin = Admin.create(connection)) {
            for (boolean loaded : new boolean[]{false, true}) {
                long first = groupOffset(admin, partition, RecoveryChannelInbox.GROUP);
                if (loaded) capture(connection, partition, first);
                var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
                var ready = new java.util.concurrent.CountDownLatch(1);
                var os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory
                        .getOperatingSystemMXBean();
                long cpu = os.getProcessCpuTime(), start = System.nanoTime();
                java.util.concurrent.Future<AnalyticsRun> worker = loaded ? executor.submit(() -> {
                    int ingested = 0;
                    int rebuilds = 0;
                    long cpuMicros = 0, rss = 0, analyticsStarted = System.nanoTime();
                    try (var bronze = new BronzeLabConsumer(sink.dataSource(), connection, partition.topic())) {
                        ready.countDown();
                        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                        while (ingested < 4 && System.nanoTime() < deadline) {
                            ingested += bronze.poll(Duration.ofMillis(200));
                            var evaluated = evaluate(target, eligibility(availability, target, bearer));
                            assertThat(evaluated.path("gold")).isEqualTo(historical.path("gold"));
                            cpuMicros += evaluated.at("/resources/cpuMicros").asLong();
                            rss = Math.max(rss, evaluated.at("/resources/residentBytes").asLong());
                            rebuilds++;
                        }
                    }
                    return new AnalyticsRun(ingested, rebuilds, (System.nanoTime() - analyticsStarted) / 1e6, cpuMicros, rss);
                }) : null;
                try {
                    if (loaded) assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                    var reads = new java.util.ArrayList<Double>();
                    var writes = new java.util.ArrayList<Double>();
                    var projection = new java.util.ArrayList<Double>();
                    int peakActive = 0;
                    for (int i = 0; i < 12; i++) {
                        long began = System.nanoTime();
                        assertThat(eligibility(availability, target, bearer)).isEqualTo("UNAVAILABLE");
                        reads.add((System.nanoTime() - began) / 1e6);
                        if (i % 3 == 0) {
                            long write = System.nanoTime();
                            tx.executeWithoutResult(status -> outbox.retired(UUID.randomUUID(), UUID.randomUUID()));
                            long commit = System.nanoTime();
                            writes.add((commit - write) / 1e6);
                            assertThat(relay.relayNext()).isTrue();
                            long expected = first + writes.size();
                            long deadline = commit + TimeUnit.SECONDS.toNanos(10);
                            while (groupOffset(admin, partition, RecoveryChannelInbox.GROUP) < expected
                                    && System.nanoTime() < deadline) Thread.sleep(20);
                            assertThat(groupOffset(admin, partition, RecoveryChannelInbox.GROUP)).isEqualTo(expected);
                            projection.add((System.nanoTime() - commit) / 1e6);
                            peakActive = Math.max(peakActive, jdbc.queryForObject("""
                                    SELECT count(*) FROM pg_stat_activity WHERE state = 'active'
                                    """, Integer.class));
                        }
                        Thread.sleep(50);
                    }
                    var analytics = loaded ? worker.get(25, TimeUnit.SECONDS) : new AnalyticsRun(0, 0, 0, 0, 0);
                    if (loaded) {
                        assertThat(analytics.ingested()).isEqualTo(4);
                        assertThat(analytics.rebuilds()).isPositive();
                        System.out.printf(java.util.Locale.ROOT,
                                "ANL003 analyticsRebuilds=%d analyticsElapsedMs=%.3f nodeCpuMicros=%d nodeMaxObservedRssBytes=%d%n",
                                analytics.rebuilds(), analytics.elapsedMs(), analytics.cpuMicros(), analytics.residentBytes());
                    }
                    var bronzeDb = new JdbcTemplate(sink.dataSource());
                    System.out.printf(java.util.Locale.ROOT,
                            "ANL003 phase=%s reads=%d writes=%d errors=0 readP95ms=%.3f writeP95ms=%.3f "
                                    + "deliveryP95ms=%.3f bronzeReceipts=%d elapsedMs=%.3f jvmCpuMs=%.3f "
                                    + "jvmHeapBytes=%d bronzeBytes=%d sampledActiveConnections=%d%n",
                            loaded ? "concurrent" : "pim-only", reads.size(), writes.size(), p95(reads), p95(writes),
                            p95(projection), analytics.ingested(), (System.nanoTime() - start) / 1e6, (os.getProcessCpuTime() - cpu) / 1e6,
                            java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                            bronzeDb.queryForObject("SELECT pg_total_relation_size('bronze.receipt')", Long.class), peakActive);
                } finally {
                    executor.shutdownNow();
                }
            }
        }
    }

    private static long groupOffset(Admin admin, TopicPartition partition, String group) throws Exception {
        return admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()
                .get(5, TimeUnit.SECONDS).get(partition).offset();
    }

    private static double p95(java.util.List<Double> values) {
        return values.stream().sorted().toList().get((int) Math.ceil(.95 * values.size()) - 1);
    }

    private String eligibility(RecoverySkuAvailability availability, RecoverySkuAvailability.Target target, String bearer) {
        var authentication = issuer.authenticate(bearer);
        var actor = identity.actor(authentication.getToken());
        if (!authentication.isAuthenticated() || actor.type() != PimJwtIdentity.ActorType.MACHINE
                || !actor.subject().equals("bronze-reader")) {
            throw new org.springframework.security.access.AccessDeniedException("Analytics eligibility denied");
        }
        return availability.check(target, "VN", "ONLINE").name();
    }

    private JsonNode evaluate(RecoverySkuAvailability.Target target, String eligibility) throws Exception {
        return evaluate(target, eligibility, cutoff);
    }

    private JsonNode evaluate(RecoverySkuAvailability.Target target, String eligibility, Instant asOf) throws Exception {
        var json = new ObjectMapper();
        var input = json.createObjectNode();
        input.put("familyId", target.familyId().toString()).put("skuId", target.skuId().toString());
        input.put("cutoff", timestamp(asOf));
        input.putObject("authority").put("pimEligibility", eligibility)
                .put("evidenceRef", "signed-bronze-reader").put("sellableUnits", 900);
        var receipts = input.putArray("receipts");
        new JdbcTemplate(sink.dataSource()).query("""
                SELECT topic, partition_id, broker_offset, ingested_at, source_value, rejection
                FROM bronze.receipt ORDER BY broker_offset
                """, row -> {
            receipts.addObject().put("topic", row.getString(1)).put("partition", row.getInt(2))
                    .put("offset", row.getLong(3)).put("ingestedAt", timestamp(row.getTimestamp(4).toInstant()))
                    .put("envelope", new String(row.getBytes(5), StandardCharsets.UTF_8))
                    .put("rejection", row.getString(6));
        });
        var observations = input.putArray("commercial");
        for (int day = 1; day <= 7; day++) {
            var date = timestamp(cutoff.minus(Duration.ofDays(day)));
            observations.addObject().put("id", "authorized-synthetic-order-" + day).put("skuId", target.skuId().toString())
                    .put("recordedAt", date).put("effectiveAt", date).put("units", 400).put("stockout", false);
        }
        observations.addObject().put("id", "late-order").put("skuId", target.skuId().toString())
                .put("recordedAt", timestamp(cutoff.plus(Duration.ofDays(1)))).put("effectiveAt", timestamp(cutoff.minusSeconds(60)))
                .put("units", 99999).put("stockout", false);
        var child = new ProcessBuilder("node", System.getProperty("pim.analytics.script"), "--stdin")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stdin = child.getOutputStream()) {
            json.writeValue(stdin, input);
        }
        var output = child.getInputStream().readAllBytes();
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isZero();
        var result = json.readTree(output);
        assertThat(result.at("/gold/units").asInt()).isEqualTo(400);
        assertThat(result.at("/silver/observationIds").toString()).doesNotContain("late-order");
        return result;
    }

    private static String timestamp(Instant instant) {
        return new java.time.format.DateTimeFormatterBuilder().appendInstant(9).toFormatter().format(instant);
    }

    @Override
    public void close() throws Exception {
        issuer.close();
        sink.close();
    }
}
