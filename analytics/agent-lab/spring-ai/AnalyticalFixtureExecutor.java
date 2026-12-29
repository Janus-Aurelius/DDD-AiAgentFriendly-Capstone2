package com.springagentic.springaiagent.adapters.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springagentic.springaiagent.core.sandbox.SandboxProfile;
import com.springagentic.springaiagent.core.spi.ToolExecutor;
import com.springagentic.springaiagent.core.spi.ToolRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Offline fixture adapter; explicitly constructed with server-side identity and authority. */
final class AnalyticalFixtureExecutor implements ToolExecutor {
    private final ObjectMapper json = new ObjectMapper();
    private final JsonNode registrations;
    private final Path root;
    private final Set<String> permissions;
    private final Set<String> scopes;
    private final Supplier<JsonNode> authority;
    private final java.util.function.Function<JsonNode, String> provider;
    private final List<String> allowed = new ArrayList<>();

    AnalyticalFixtureExecutor(Path root, ToolRegistry registry, Set<String> permissions, Set<String> scopes,
                              Supplier<JsonNode> authority) throws Exception {
        this(root, registry, permissions, scopes, authority, null);
    }

    AnalyticalFixtureExecutor(Path root, ToolRegistry registry, Set<String> permissions, Set<String> scopes,
                              Supplier<JsonNode> authority, java.util.function.Function<JsonNode, String> provider)
            throws Exception {
        this.root = root;
        this.permissions = Set.copyOf(permissions);
        this.scopes = Set.copyOf(scopes);
        this.authority = authority;
        this.provider = provider;
        registrations = json.readTree(root.resolve("tools.v1.json").toFile()).path("tools");
        registrations.properties().forEach(entry -> {
            var definition = entry.getValue();
            if (this.permissions.contains(definition.path("permission").asText())) {
                registry.registerTool(entry.getKey(), "Analytical lab " + entry.getKey(),
                        definition.path("inputSchema").toString(), !definition.path("sideEffects").isEmpty(),
                        definition.path("requiresHumanApproval").asBoolean(), SandboxProfile.COMPUTE);
                allowed.add(entry.getKey());
            }
        });
    }

    List<String> allowedTools() {
        return List.copyOf(allowed);
    }

    @Override
    public boolean supports(String name) {
        return allowed.contains(name);
    }

    @Override
    public String execute(String name, String arguments) {
        if (!supports(name)) return error("DENIED");
        final JsonNode input;
        try {
            input = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(arguments);
        } catch (Exception invalid) {
            return error("INVALID_INPUT");
        }
        if (input == null || !input.isObject() || !input.path("scopeId").isTextual()) return error("INVALID_INPUT");
        if (!scopes.contains(input.path("scopeId").asText())) return error("DENIED");
        var call = json.createObjectNode();
        call.putObject("request").put("contractVersion", 1).put("operation", name).set("input", input);
        if (provider != null) {
            try {
                return provider.apply(call.path("request"));
            } catch (RuntimeException unavailable) {
                return error("UNAVAILABLE");
            }
        }
        call.set("authority", authority.get());
        Process process = null;
        try {
            process = new ProcessBuilder("node", root.resolve("fixture-cli.mjs").toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try (var stdin = process.getOutputStream()) {
                json.writeValue(stdin, call);
            }
            // Fixture replies fit in one pipe buffer. This deadline also limits calls during an outage.
            int timeout = registrations.path(name).at("/execution/fixtureTimeoutMs").asInt();
            if (!process.waitFor(timeout, TimeUnit.MILLISECONDS) || process.exitValue() != 0) return error("UNAVAILABLE");
            return json.readTree(process.getInputStream()).toString();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return error("UNAVAILABLE");
        } catch (Exception unavailable) {
            return error("UNAVAILABLE");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    private String error(String code) {
        return json.createObjectNode().put("contractVersion", 1).put("code", code).toString();
    }
}
