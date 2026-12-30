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

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalyticalEngineIT {
    @Test
    void dispatchesExplicitReadOnlyToolsAndReturnsProviderOutcomes() throws Exception {
        var root = Path.of(System.getProperty("pim.analytics.fixture"));
        var json = new ObjectMapper();
        var scenarioState = json.createObjectNode();
        var registry = new JacksonToolRegistry();
        var executor = new AnalyticalFixtureExecutor(root, registry,
                Set.of("analytics:read", "analytics:eligibility", "analytics:scenario", "analytics:evidence"),
                Set.of("vn-online-sku1"), () -> scenarioState);
        assertFalse(registry.isMutating("evaluateScenario"));
        assertFalse(executor.supports("publishPlan"));
        var registrations = json.readTree(root.resolve("tools.v1.json").toFile()).path("tools");
        var actions = new ArrayDeque<ReasoningResult>();
        for (var entry : registrations.properties()) {
            actions.add(new ReasoningResult.Action(entry.getKey(), entry.getValue().at("/example/input").toString(), ""));
        }
        actions.add(new ReasoningResult.Action("publishPlan", "{}", ""));
        actions.add(new ReasoningResult.Action("getForecast", "{ malformed", ""));
        actions.add(new ReasoningResult.Action("getForecast",
                "{\"scopeId\":\"foreign\",\"forecastVersion\":\"abc\"}", ""));
        actions.add(new ReasoningResult.Action("getForecast",
                "{\"scopeId\":\"vn-online-sku1\",\"forecastVersion\":\"missing\"}", ""));
        var compare = new ReasoningResult.Action("compareScenarios",
                registrations.at("/compareScenarios/example/input").toString(), "");
        actions.add(compare);
        actions.add(compare);
        actions.add(compare);
        actions.add(new ReasoningResult.FinalAnswer("Verified outcomes"));

        var planner = mock(Planner.class);
        var reasoner = mock(Reasoner.class);
        var memory = mock(MemoryStore.class);
        when(memory.getThreadHistory(anyString())).thenReturn(List.of());
        when(planner.createPlan(any(), anyList())).thenReturn(new Plan(List.of(new Step("1", "Review", "Evidence"))));
        var observations = new java.util.ArrayList<String>();
        when(reasoner.think(any(), any(), anyList())).thenAnswer(invocation -> {
            if (actions.size() == 4) scenarioState.put("expiry", 9);
            if (actions.size() == 3) scenarioState.put("expiry", 50).put("eligibility", "WITHHELD");
            if (actions.size() == 2) scenarioState.put("outage", true);
            return actions.removeFirst();
        });
        var guardrails = new LlmProperties.GuardrailProperties(40, 2, 5, 10000, 2048, List.of(), false);
        var engine = new ExecutionEngine(planner, reasoner, executor, memory, (value, limit) -> {
            observations.add(value);
            return value;
        }, registry, null, mock(SecretRedactor.class), new LlmProperties(guardrails, List.of(), true, Map.of()),
                OpenTelemetry.noop().getTracer("analytics-fixture"), mock(AgentEvaluator.class));
        var result = engine.runComplexTask("fixture", "Evaluate and revise", new AgentDefinition(
                "analytics-fixture", "Use governed evidence", executor.allowedTools(), 0));
        assertEquals("SUCCESS", result.getStatus());
        assertEquals(List.of("OK", "OK", "OK", "OK", "OK", "OK", "INVALID_INPUT", "DENIED",
                "UNKNOWN", "STALE", "WITHHELD", "UNAVAILABLE"),
                observations.stream().map(value -> {
                    try { return json.readTree(value).path("code").asText(); }
                    catch (Exception invalid) { throw new AssertionError(invalid); }
                }).toList());
        assertTrue(observations.get(4).contains("\"spendMinor\":1500"));
        assertTrue(observations.get(5).contains("bronze-fixture-1"));
    }
}
