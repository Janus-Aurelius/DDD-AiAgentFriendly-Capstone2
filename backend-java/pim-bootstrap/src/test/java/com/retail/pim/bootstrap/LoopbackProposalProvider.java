package com.retail.pim.bootstrap;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimProposalCommands;
import com.retail.pim.bootstrap.security.PimCatalogDiscovery;
import com.retail.pim.bootstrap.security.PimProposalEvidence;
import com.retail.pim.bootstrap.security.PimProposalReviews;
import com.retail.pim.bootstrap.security.PimSupplierProposals;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ProposalConflict;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.shared.exceptions.DomainException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Test-only HTTP boundary. Opaque fixture credentials resolve to pre-authenticated lab principals. */
final class LoopbackProposalProvider implements AutoCloseable {
    private static final int MAX_BODY_BYTES = 65_536;

    record Value(String type, JsonNode value, String unit) {
        AttributeValue typed() {
            if (type == null || value == null) {
                throw new IllegalArgumentException();
            }
            return switch (type) {
                case "STRING" -> {
                    if (!value.isTextual()) throw new IllegalArgumentException();
                    yield new AttributeValue(AttributeValue.AttributeType.STRING, value.textValue(), unit);
                }
                case "NUMBER" -> {
                    if (!value.isNumber()) throw new IllegalArgumentException();
                    yield AttributeValue.ofNumber(value.numberValue(), unit);
                }
                case "BOOLEAN" -> {
                    if (!value.isBoolean()) throw new IllegalArgumentException();
                    yield new AttributeValue(AttributeValue.AttributeType.BOOLEAN, value.booleanValue(), unit);
                }
                default -> throw new IllegalArgumentException();
            };
        }
    }

    record Submit(UUID key, Target target, UUID evidenceId, Map<String, Value> diff, BigDecimal confidence) {}

    private final ObjectMapper json = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    record SupplierProposal(UUID receiptId, long familyVersion, long skuVersion) {}

    record Historical(PimCatalogDiscovery.Subject subject, PimCatalogDiscovery.Scope scope, long version) {}
    record Progress(Target target, UUID proposalId) {}

    private final PimCatalogDiscovery discovery;
    private final HttpServer server;
    private final PimSupplierProposals supplier;
    private final PimProposalCommands commands;
    private final PimProposalEvidence evidence;
    private final PimProposalReviews reviews;
    private final Function<String, JwtAuthenticationToken> authenticate;

    LoopbackProposalProvider(PimProposalCommands commands, PimProposalEvidence evidence,
                             Map<String, JwtAuthenticationToken> credentials) throws IOException {
        this(commands, evidence, null, credentials);
    }

    LoopbackProposalProvider(PimProposalCommands commands, PimProposalEvidence evidence, PimProposalReviews reviews,
                             Map<String, JwtAuthenticationToken> credentials) throws IOException {
        this(commands, evidence, reviews, null, credentials);
    }

    LoopbackProposalProvider(PimProposalCommands commands, PimProposalEvidence evidence, PimProposalReviews reviews,
                             PimSupplierProposals supplier, Map<String, JwtAuthenticationToken> credentials) throws IOException {
        this(commands, evidence, reviews, supplier, null, credentials);
    }

    LoopbackProposalProvider(PimProposalCommands commands, PimProposalEvidence evidence, PimProposalReviews reviews,
                             PimSupplierProposals supplier, PimCatalogDiscovery discovery,
                             Map<String, JwtAuthenticationToken> credentials) throws IOException {
        this(commands, evidence, reviews, supplier, discovery, Map.copyOf(credentials)::get);
    }

    LoopbackProposalProvider(PimProposalCommands commands, PimProposalEvidence evidence, PimProposalReviews reviews,
                             PimSupplierProposals supplier, PimCatalogDiscovery discovery,
                             Function<String, JwtAuthenticationToken> authenticate) throws IOException {
        this.discovery = discovery;
        this.supplier = supplier;
        this.commands = commands;
        this.evidence = evidence;
        this.reviews = reviews;
        this.authenticate = authenticate;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            if (!"POST".equals(exchange.getRequestMethod())
                    || !(("/proposals".equals(path) && commands != null)
                         || ("/proposal-evidence".equals(path) && evidence != null)
                         || ("/proposal-review".equals(path) && reviews != null)
                         || ("/supplier-proposal".equals(path) && supplier != null)
                         || (discovery != null && ("/working".equals(path) || "/historical".equals(path)
                         || "/proposal-progress".equals(path))))) {
                reply(exchange, 404, Map.of("error", "not_found"));
                return;
            }
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            var actor = authentication(authorization);
            if (actor == null) {
                exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                reply(exchange, 401, Map.of("error", "unauthenticated"));
                return;
            }
            try {
                byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
                if (body.length > MAX_BODY_BYTES) {
                    throw new IllegalArgumentException();
                }
                Object result = switch (path) {
                    case "/proposals" -> commands.submit(actor, submission(json.readValue(body, Submit.class)));
                    case "/proposal-evidence" -> evidence.read(actor, json.readValue(body, PimProposalEvidence.Request.class));
                    case "/working" -> discovery.working(actor, json.readValue(body, PimCatalogDiscovery.Subject.class));
                    case "/historical" -> {
                        var request = json.readValue(body, Historical.class);
                        yield discovery.historical(actor, request.subject(), request.scope(), request.version());
                    }
                    case "/proposal-progress" -> {
                        var request = json.readValue(body, Progress.class);
                        yield discovery.progress(actor, request.target(), request.proposalId());
                    }
                    case "/supplier-proposal" -> {
                        var request = json.readValue(body, SupplierProposal.class);
                        yield supplier.propose(actor, request.receiptId(), request.familyVersion(), request.skuVersion());
                    }
                    case "/proposal-review" -> reviews.decide(actor, json.readValue(body, PimProposalReviews.Request.class));
                    default -> throw new IllegalStateException("Unregistered fixture operation");
                };
                reply(exchange, 200, result);
            } catch (AccessDeniedException denied) {
                reply(exchange, 403, Map.of("error", "forbidden"));
            } catch (ProposalConflict conflict) {
                reply(exchange, 409, Map.of("error", "proposal_conflict"));
            } catch (DomainException | JsonProcessingException | IllegalArgumentException invalid) {
                reply(exchange, 422, Map.of("error", "invalid_proposal"));
            }
        }
    }

    private JwtAuthenticationToken authentication(String authorization) {
        if (authorization == null) {
            return null;
        }
        try {
            return authenticate.apply(authorization);
        } catch (JwtException invalid) {
            return null;
        }
    }

    private PimProposalCommands.Request submission(Submit input) {
        if (input == null || input.diff() == null) {
            throw new IllegalArgumentException();
        }
        var fields = new HashMap<String, AttributeValue>();
        input.diff().forEach((key, value) -> {
            if (value == null) throw new IllegalArgumentException();
            fields.put(key, value.typed());
        });
        return new PimProposalCommands.Request(input.key(), input.target(), input.evidenceId(), fields, input.confidence());
    }

    private void reply(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] data = json.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, data.length);
        exchange.getResponseBody().write(data);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
