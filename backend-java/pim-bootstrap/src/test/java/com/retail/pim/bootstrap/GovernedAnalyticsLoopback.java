package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Test-only adapter. The owning journey supplies the actual Gold read and signed PIM guard. */
final class GovernedAnalyticsLoopback {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> OPERATIONS = Set.of("readMetric", "getForecast", "getEvidence",
            "checkCurrentEligibility", "evaluateScenario", "compareScenarios");

    interface Scenario {
        JsonNode evaluate(String current, JsonNode budgets) throws Exception;
    }

    static void verify(String command, String token, String version, boolean eligible, Instant publishedAt,
                       Function<String, String> authority, Supplier<JsonNode> gold, Scenario scenario) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/analytical-tool", exchange ->
                serve(exchange, version, publishedAt, authority, gold, scenario));
        server.start();
        try {
            var builder = new ProcessBuilder("bash", command).inheritIO();
            builder.environment().put("PIM_ANALYTICS_ENGINE_TEST", "GovernedAnalyticsEngineIT");
            builder.environment().put("PIM_ANALYTICS_LAB_URL",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/analytical-tool");
            builder.environment().put("PIM_ANALYTICS_LAB_TOKEN", token);
            builder.environment().put("PIM_ANALYTICS_LAB_VERSION", version);
            builder.environment().put("PIM_ANALYTICS_LAB_ELIGIBLE", Boolean.toString(eligible));
            builder.environment().put("PIM_ANALYTICS_LAB_STALE", Boolean.toString(
                    !publishedAt.plusSeconds(86400).isAfter(Instant.now())));
            var runner = builder.start();
            try {
                assertThat(runner.waitFor(120, TimeUnit.SECONDS)).isTrue();
                assertThat(runner.exitValue()).isZero();
                System.out.printf("ANL004_EXTERNAL governedGold=true currentEligibility=%s verified=true%n",
                        eligible ? "ELIGIBLE" : "UNAVAILABLE");
            } finally {
                if (runner.isAlive()) runner.destroyForcibly();
            }
        } finally {
            server.stop(0);
        }
    }

    private static void serve(HttpExchange exchange, String version, Instant publishedAt,
                              Function<String, String> authority, Supplier<JsonNode> gold, Scenario scenario)
            throws java.io.IOException {
        try (exchange) {
            ObjectNode response;
            try {
                response = evaluate(exchange, version, publishedAt, authority, gold, scenario);
            } catch (org.springframework.security.access.AccessDeniedException
                     | org.springframework.security.oauth2.jwt.JwtException denied) {
                response = reply("DENIED");
            } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
                response = reply("INVALID_INPUT");
            } catch (Exception unavailable) {
                response = reply("UNAVAILABLE");
            }
            var body = JSON.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static ObjectNode evaluate(HttpExchange exchange, String version, Instant publishedAt,
                                       Function<String, String> authority, Supplier<JsonNode> gold, Scenario scenario)
            throws Exception {
        if (!exchange.getRequestMethod().equals("POST")) return reply("INVALID_INPUT");
        String bearer = exchange.getRequestHeaders().getFirst("Authorization");
        if (bearer == null) return reply("DENIED");
        String current = authority.apply(bearer);
        var bytes = exchange.getRequestBody().readNBytes(8193);
        if (bytes.length > 8192) return reply("INVALID_INPUT");
        var request = JSON.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readTree(bytes);
        var input = request.path("input");
        String operation = request.path("operation").asText();
        if (!OPERATIONS.contains(operation)) return reply("DENIED");
        if (request.path("contractVersion").asInt() != 1 || !input.isObject()
                || !input.path("scopeId").isTextual()) return reply("INVALID_INPUT");
        if (!input.path("scopeId").asText().equals("vn-online-sku1")) return reply("DENIED");
        var exactFields = switch (operation) {
            case "checkCurrentEligibility" -> Set.of("scopeId");
            case "getEvidence" -> Set.of("scopeId", "evidenceId");
            case "readMetric" -> Set.of("scopeId", "metricId");
            case "getForecast" -> Set.of("scopeId", "forecastVersion");
            default -> Set.of("scopeId", "forecastVersion", "budgetsMinor");
        };
        if (input.size() != exactFields.size() || !exactFields.stream().allMatch(input::has)
                || !exactFields.stream().filter(key -> !key.equals("budgetsMinor"))
                        .allMatch(key -> input.path(key).isTextual())) return reply("INVALID_INPUT");
        if (operation.equals("checkCurrentEligibility")) {
            var observed = Instant.now();
            return ok(JSON.createObjectNode().put("state", current).put("observedAt", observed.toEpochMilli())
                    .put("freshUntil", observed.plusSeconds(30).toEpochMilli()));
        }
        if ((input.has("forecastVersion") && !version.equals(input.path("forecastVersion").asText()))
                || (input.has("evidenceId") && !version.equals(input.path("evidenceId").asText()))
                || (input.has("metricId") && !input.path("metricId").asText().equals("expected-demand"))) {
            return reply("UNKNOWN");
        }
        var artifact = gold.get();
        boolean stale = !publishedAt.plusSeconds(86400).isAfter(Instant.now());
        if (operation.equals("getForecast")) return ok(JSON.createObjectNode().put("version", version)
                .put("units", artifact.path("units").asDouble()).put("evidenceId", version).put("stale", stale)
                .put("targetAt", artifact.path("targetAt").asText())
                .put("skuId", artifact.path("skuId").asText())
                .put("freshUntil", publishedAt.plusSeconds(86400).toEpochMilli()));
        if (operation.equals("getEvidence")) {
            var value = JSON.createObjectNode().put("evidenceId", version).put("forecastVersion", version);
            var receipts = value.putArray("receiptIds");
            artifact.path("receipts").forEach(receipt -> receipts.add(receipt.path("id").asText()));
            value.putArray("assumptionIds").add("synthetic-daily-response-v1");
            return ok(value);
        }
        if (stale) return reply("STALE");
        if (operation.equals("readMetric")) return ok(JSON.createObjectNode().put("metricId", "expected-demand")
                .put("definitionVersion", "gold-expected-units-v1").put("units", artifact.path("units").asDouble())
                .put("freshUntil", publishedAt.plusSeconds(86400).toEpochMilli()).put("evidenceId", version));
        var budgets = input.path("budgetsMinor");
        if (!budgets.isArray() || budgets.size() != 3 || budgets.path(0).asLong(-1) != 0) return reply("INVALID_INPUT");
        var unique = new HashSet<Long>();
        for (var budget : budgets) {
            if (!budget.isIntegralNumber() || !budget.canConvertToLong() || budget.asLong() < 0
                    || budget.asLong() > 9007199254740991L || !unique.add(budget.asLong())) return reply("INVALID_INPUT");
        }
        if (!current.equals("ELIGIBLE")) return reply("UNAVAILABLE");
        var computed = (ObjectNode) scenario.evaluate(current, budgets);
        if (!authority.apply(bearer).equals("ELIGIBLE")) return reply("UNAVAILABLE");
        computed.put("evidenceId", version);
        if (operation.equals("compareScenarios")) {
            var comparison = computed.putArray("comparison");
            for (int i = 1; i < budgets.size(); i++) {
                var plan = computed.path("scenarios").get(i);
                comparison.addObject().put("spendMinor", plan.path("spendMinor").asLong())
                        .put("expectedIncrementalNetRevenueMinor", plan.path("expectedIncrementalNetRevenueMinor").asDouble())
                        .put("expectedIncrementalContributionAfterMarketingMinor",
                                plan.path("expectedIncrementalContributionAfterMarketingMinor").asDouble());
            }
        }
        return ok(computed);
    }

    private static ObjectNode reply(String code) {
        return JSON.createObjectNode().put("contractVersion", 1).put("code", code);
    }

    private static ObjectNode ok(JsonNode value) {
        return reply("OK").set("value", value);
    }
}
