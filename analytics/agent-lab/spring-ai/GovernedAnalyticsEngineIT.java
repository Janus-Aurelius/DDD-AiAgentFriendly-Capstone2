package com.springagentic.springaiagent.adapters.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springagentic.springaiagent.core.domain.Plan;
import com.springagentic.springaiagent.core.domain.ReasoningResult;
import com.springagentic.springaiagent.core.domain.Step;
import com.springagentic.springaiagent.core.engine.AgentEvaluator;
import com.springagentic.springaiagent.core.engine.ExecutionEngine;
import com.springagentic.springaiagent.core.engine.Planner;
import com.springagentic.springaiagent.core.engine.Reasoner;
import com.springagentic.springaiagent.core.security.SecretRedactor;
import com.springagentic.springaiagent.core.spi.MemoryStore;
import com.springagentic.springaiagent.framework.config.LlmProperties;
import com.springagentic.springaiagent.framework.registry.AgentDefinition;
import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GovernedAnalyticsEngineIT {
    @Test
    void bindsRealGoldAndCurrentPim() throws Exception {
        var json = new ObjectMapper();
        var uri = URI.create(System.getenv("PIM_ANALYTICS_LAB_URL"));
        assertEquals("http", uri.getScheme());
        assertEquals("127.0.0.1", uri.getHost());
        String bearer = System.getenv("PIM_ANALYTICS_LAB_TOKEN");
        String version = System.getenv("PIM_ANALYTICS_LAB_VERSION");
        boolean eligible = Boolean.parseBoolean(System.getenv("PIM_ANALYTICS_LAB_ELIGIBLE"));
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var anonymous = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals("DENIED", json.readTree(anonymous.body()).path("code").asText());
        var registry = new JacksonToolRegistry();
        var executor = new AnalyticalFixtureExecutor(Path.of(System.getProperty("pim.analytics.fixture")),
                registry, Set.of("analytics:read", "analytics:eligibility", "analytics:scenario", "analytics:evidence"),
                Set.of("vn-online-sku1"), json::createObjectNode, request -> {
                    try {
                        var reply = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4))
                                .header("Authorization", bearer).header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(request.toString())).build(),
                                HttpResponse.BodyHandlers.ofString());
                        if (reply.statusCode() != 200) throw new IllegalStateException("Provider transport failure");
                        return reply.body();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted", interrupted);
                    } catch (java.io.IOException unavailable) {
                        throw new IllegalStateException("Unavailable", unavailable);
                    }
                });
        var actions = new ArrayDeque<ReasoningResult>();
        var input = json.createObjectNode().put("scopeId", "vn-online-sku1");
        actions.add(new ReasoningResult.Action("getForecast", input.deepCopy().put("forecastVersion", version).toString(), ""));
        actions.add(new ReasoningResult.Action("getForecast", input.deepCopy().put("forecastVersion", "absent").toString(), ""));
        actions.add(new ReasoningResult.Action("getEvidence", input.deepCopy().put("evidenceId", version).toString(), ""));
        actions.add(new ReasoningResult.Action("readMetric", input.deepCopy().put("metricId", "expected-demand").toString(), ""));
        actions.add(new ReasoningResult.Action("checkCurrentEligibility", input.toString(), ""));
        for (String tool : List.of("evaluateScenario", "compareScenarios")) {
            var request = input.deepCopy().put("forecastVersion", version);
            request.putArray("budgetsMinor").add(0)
                    .add(tool.equals("evaluateScenario") ? 2_000_000 : 1_500_000).add(500_000);
            actions.add(new ReasoningResult.Action(tool, request.toString(), ""));
        }
        var invalid = input.deepCopy().put("forecastVersion", version);
        invalid.putArray("budgetsMinor").add(0).add(500_000).add(500_000);
        actions.add(new ReasoningResult.Action("evaluateScenario", invalid.toString(), ""));
        actions.add(new ReasoningResult.FinalAnswer("Recorded governed evidence"));
        var planner = mock(Planner.class);
        var reasoner = mock(Reasoner.class);
        var memory = mock(MemoryStore.class);
        when(memory.getThreadHistory(anyString())).thenReturn(List.of());
        when(planner.createPlan(any(), anyList())).thenReturn(new Plan(List.of(new Step("1", "Review", "Evidence"))));
        when(reasoner.think(any(), any(), anyList())).thenAnswer(invocation -> actions.removeFirst());
        var observations = new ArrayList<String>();
        var guardrails = new LlmProperties.GuardrailProperties(40, 2, 5, 10000, 2048, List.of(), false);
        var engine = new ExecutionEngine(planner, reasoner, executor, memory, (value, limit) -> {
            observations.add(value);
            return value;
        }, registry, null, mock(SecretRedactor.class), new LlmProperties(guardrails, List.of(), true, Map.of()),
                OpenTelemetry.noop().getTracer("governed-analytics"), mock(AgentEvaluator.class));
        assertEquals("SUCCESS", engine.runComplexTask("governed", "Review evidence",
                new AgentDefinition("analytics-lab", "Use governed evidence", executor.allowedTools(), 0)).getStatus());
        assertEquals(8, observations.size());
        assertEquals(version, json.readTree(observations.get(0)).at("/value/version").asText());
        assertEquals("UNKNOWN", json.readTree(observations.get(1)).path("code").asText());
        assertTrue(json.readTree(observations.get(2)).at("/value/receiptIds").size() > 0);
        assertEquals("expected-demand", json.readTree(observations.get(3)).at("/value/metricId").asText());
        assertEquals(eligible ? "ELIGIBLE" : "UNAVAILABLE", json.readTree(observations.get(4)).at("/value/state").asText());
        for (int i = 5; i <= 6; i++) {
            var scenario = json.readTree(observations.get(i));
            assertEquals(eligible ? "OK" : "UNAVAILABLE", scenario.path("code").asText());
            if (eligible) {
                assertEquals(version, scenario.at("/value/scenarios/1/forecastVersion").asText());
                assertEquals("FLOOR_EACH_SUPPLY_CAPPED_PLAN",
                        scenario.at("/value/scenarios/1/operationalRounding").asText());
            } else {
                assertFalse(scenario.has("value"));
            }
        }
        assertEquals("INVALID_INPUT", json.readTree(observations.get(7)).path("code").asText());
        if (eligible) assertEquals(1_500_000,
                json.readTree(observations.get(6)).at("/value/comparison/0/spendMinor").asLong());
    }
}
