package com.springagentic.springaiagent.adapters.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.springagentic.springaiagent.core.domain.Plan;
import com.springagentic.springaiagent.core.domain.ReasoningResult;
import com.springagentic.springaiagent.core.domain.Step;
import com.springagentic.springaiagent.core.engine.AgentEvaluator;
import com.springagentic.springaiagent.core.engine.ExecutionEngine;
import com.springagentic.springaiagent.core.engine.Planner;
import com.springagentic.springaiagent.core.engine.Reasoner;
import com.springagentic.springaiagent.core.sandbox.SandboxProfile;
import com.springagentic.springaiagent.core.security.SecretRedactor;
import com.springagentic.springaiagent.core.spi.MemoryStore;
import com.springagentic.springaiagent.core.spi.ToolExecutor;
import com.springagentic.springaiagent.framework.config.LlmProperties;
import com.springagentic.springaiagent.framework.registry.AgentDefinition;
import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SemanticGoldEngineIT {
    private static final String SCOPE = "vn-online-sku1";
    private static final List<String> TOOLS = List.of(
            "discoverSemantics", "describeSemantics", "executeQuery", "evaluateScenario");

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "PIM_ANALYTICS_LAB_URL", matches = ".+")
    void deterministicProfileUsesBoundedDiscoveryAgainstRealGoldAndPim() throws Exception {
        var observations = run(TOOLS, (json, recorded) -> {
            if (recorded.isEmpty()) return action("discoverSemantics",
                    json.createObjectNode().put("scopeId", SCOPE).put("terms", "Scoped analytical SKU"));
            var discovery = recorded.get(0);
            var request = json.createObjectNode().put("scopeId", SCOPE)
                    .put("revision", discovery.path("revision").asText()).put("digest", discovery.path("digest").asText());
            var target = discovery.path("target");
            return switch (recorded.size()) {
                case 1 -> {
                    var descriptor = discovery.path("records").get(0);
                    request.putArray("refs").addObject().put("id", descriptor.path("id").asText())
                            .put("version", descriptor.path("version").asInt());
                    yield action("describeSemantics", request);
                }
                case 2 -> {
                    String coordinate = recorded.get(1).at("/records/0/coordinate").asText();
                    String field = coordinate.substring("Query.".length());
                    request.put("document", "query ($scope: ID!, $v: ID!) { " + field
                            + "(scopeId:$scope) { skuId forecast(version:$v) { version targetAt stale } eligibility { state } } }");
                    request.putObject("variables").put("scope", SCOPE).put("v", target.path("version").asText());
                    yield action("executeQuery", request);
                }
                case 3 -> {
                    var forecast = recorded.get(2).at("/data/analyticalSku/forecast/version");
                    request.putObject("input").put("forecastVersion", forecast.asText())
                            .putArray("budgetsMinor").add(0).add(2_000_000).add(500_000);
                    yield action("evaluateScenario", request);
                }
                default -> new ReasoningResult.FinalAnswer("Deterministic semantic path verified");
            };
        });
        assertEquals(4, observations.size());
        for (int i = 0; i < 3; i++) assertEquals("OK", observations.get(i).path("code").asText());
        boolean eligible = Boolean.parseBoolean(System.getenv("PIM_ANALYTICS_LAB_ELIGIBLE"));
        assertEquals(eligible ? "ELIGIBLE" : "UNAVAILABLE",
                observations.get(2).at("/data/analyticalSku/eligibility/state").asText());
        boolean stale = Boolean.parseBoolean(System.getenv("PIM_ANALYTICS_LAB_STALE"));
        assertEquals(stale, observations.get(2).at("/data/analyticalSku/forecast/stale").asBoolean());
        assertEquals(stale ? "STALE" : eligible ? "OK" : "UNAVAILABLE", observations.get(3).path("code").asText());
        if (stale) System.out.println("SEM001 pinned executor preserved stale classification");
        if (stale || !eligible) assertFalse(observations.get(3).has("value"));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "PIM_SEMANTIC_PROPOSAL_INPUT", matches = ".+")
    void deterministicProfileQueriesNativeTargetAndReplaysProposal() throws Exception {
        String scope = "native-proposal-test";
        var fixture = new ObjectMapper().readTree(System.getenv("PIM_SEMANTIC_PROPOSAL_INPUT"));
        var observed = run(List.of("discoverSemantics", "describeSemantics", "executeQuery", "submitProposal"),
                (json, recorded) -> {
            var request = json.createObjectNode().put("scopeId", scope);
            if (recorded.isEmpty()) return action("discoverSemantics", request.put("terms", "Product GraphQL binding"));
            var descriptor = recorded.get(0);
            request.put("revision", descriptor.path("revision").asText()).put("digest", descriptor.path("digest").asText());
            if (recorded.size() == 1) {
                request.putArray("refs").addObject().put("id", descriptor.at("/records/0/id").asText())
                        .put("version", descriptor.at("/records/0/version").asInt());
                return action("describeSemantics", request);
            }
            if (recorded.size() == 2) {
                String field = recorded.get(1).at("/records/0/coordinate").asText().substring("Query.".length());
                return action("executeQuery", request.put("document", "{ " + field + "(scopeId:\"" + scope
                        + "\") { proposalTarget { familyId skuId categoryId familyVersion skuVersion schemaVersion }"
                        + " category { version } } }"));
            }
            if (recorded.size() == 3) {
                var target = (ObjectNode) recorded.get(2).at("/data/product/proposalTarget").deepCopy();
                for (String key : List.of("familyVersion", "skuVersion", "schemaVersion")) {
                    target.put(key, Long.parseLong(target.path(key).asText()));
                }
                var proposal = (ObjectNode) fixture.path("request").deepCopy();
                proposal.set("target", target);
                return action("submitProposal", request.set("input", proposal));
            }
            return new ReasoningResult.FinalAnswer("Await independent human review");
        });
        assertEquals(4, observed.size());
        for (var result : observed) assertEquals("OK", result.path("code").asText());
        assertEquals(fixture.path("receipt"), observed.get(3).path("receipt"));
    }

    private List<JsonNode> run(List<String> tools,
                               java.util.function.BiFunction<ObjectMapper, List<JsonNode>, ReasoningResult> next)
            throws Exception {
        var json = new ObjectMapper();
        var registry = new JacksonToolRegistry();
        for (String tool : tools) {
            registry.registerTool(tool, "Scoped analytical lab contract", "{\"type\":\"object\"}",
                    tool.equals("submitProposal"), false, SandboxProfile.COMPUTE);
        }
        Path script = Path.of(System.getProperty("pim.analytics.fixture"))
                .resolveSibling("semantic-lab").resolve("consumer-lab.mjs");
        var observations = new ArrayList<JsonNode>();
        var executor = new ToolExecutor() {
            private int totalBytes;
            private int acceptedCalls;
            private int limitRejections;
            private int deniedCalls;

            String counters() {
                return "SEM001_CONTEXT calls=" + acceptedCalls + " bytes=" + totalBytes
                        + " limitRejections=" + limitRejections + " denied=" + deniedCalls;
            }

            @Override public boolean supports(String name) { return tools.contains(name); }

            @Override public String execute(String name, String arguments) {
                if (!supports(name)) {
                    deniedCalls++;
                    return "{\"code\":\"DENIED\"}";
                }
                int bytes = arguments.getBytes(StandardCharsets.UTF_8).length;
                if (bytes > 4096 || totalBytes + bytes > 16000) {
                    limitRejections++;
                    return "{\"code\":\"LIMIT\"}";
                }
                totalBytes += bytes;
                Process process = null;
                try {
                    var envelope = json.createObjectNode().put("operation", name);
                    envelope.set("request", json.readTree(arguments));
                    var child = new ProcessBuilder("node", script.toString())
                            .redirectError(ProcessBuilder.Redirect.DISCARD);
                    process = child.start();
                    try (var stdin = process.getOutputStream()) { json.writeValue(stdin, envelope); }
                    if (!process.waitFor(8, TimeUnit.SECONDS) || process.exitValue() != 0) {
                        return "{\"code\":\"UNAVAILABLE\"}";
                    }
                    var data = process.getInputStream().readNBytes(4097);
                    if (data.length > 4096 || totalBytes + data.length > 16000) {
                        limitRejections++;
                        return "{\"code\":\"LIMIT\"}";
                    }
                    totalBytes += data.length;
                    acceptedCalls++;
                    return new String(data, StandardCharsets.UTF_8);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return "{\"code\":\"UNAVAILABLE\"}";
                } catch (Exception unavailable) {
                    return "{\"code\":\"UNAVAILABLE\"}";
                } finally {
                    if (process != null && process.isAlive()) process.destroyForcibly();
                }
            }
        };
        assertEquals("{\"code\":\"DENIED\"}", executor.execute("publish", "{}"));
        assertEquals("{\"code\":\"LIMIT\"}", executor.execute("executeQuery", "x".repeat(4097)));

        var planner = mock(Planner.class);
        var reasoner = mock(Reasoner.class);
        var memory = mock(MemoryStore.class);
        when(memory.getThreadHistory(anyString())).thenReturn(List.of());
        when(planner.createPlan(any(), anyList())).thenReturn(new Plan(List.of(new Step("1", "Inspect", "Evidence"))));
        when(reasoner.think(any(), any(), anyList())).thenAnswer(invocation -> next.apply(json, observations));
        var guardrails = new LlmProperties.GuardrailProperties(10, 1, 5, 10000, 2048, List.of(), false);
        var engine = new ExecutionEngine(planner, reasoner, executor, memory, (value, limit) -> {
            try { observations.add(json.readTree(value)); }
            catch (Exception invalid) { throw new AssertionError(invalid); }
            return value;
        }, registry, null, mock(SecretRedactor.class), new LlmProperties(guardrails, List.of(), true, Map.of()),
                OpenTelemetry.noop().getTracer("semantic-gold"), mock(AgentEvaluator.class));
        assertEquals("SUCCESS", engine.runComplexTask("semantic-gold", "Check bounded launch",
                new AgentDefinition("semantic-lab", "Use scoped evidence", tools, 0)).getStatus());
        assertEquals(observations.size(), executor.acceptedCalls);
        assertTrue(executor.totalBytes <= 16000);
        assertTrue(executor.limitRejections >= 1);
        assertTrue(executor.deniedCalls >= 1);
        System.out.println(executor.counters());
        return observations;
    }

    private static ReasoningResult.Action action(String tool, ObjectNode request) {
        return new ReasoningResult.Action(tool, request.toString(), "");
    }
}
