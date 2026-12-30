package com.retail.pim.bootstrap.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Evidence;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;

/** Opt-in supplier receipt to governed proposal. The mapping is assembled from approved bindings. */
public final class PimSupplierProposals {
    public record Source(UUID supplierId, String externalCode, UUID categoryId) {}
    public record Destination(UUID familyId, UUID skuId) {}
    public record Mapping(Destination destination, Set<Actor> submitters) {
        public Mapping {
            java.util.Objects.requireNonNull(destination);
            submitters = Set.copyOf(submitters);
        }
    }

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final PostgresSupplierIntake intake;
    private final PimProposalCommands proposals;
    private final TransactionOperations transactions;
    private final Map<Source, Mapping> mappings;
    private final ObjectReader json;

    public PimSupplierProposals(PimJwtIdentity identity, PimCommandFailures failures, PostgresSupplierIntake intake,
                                PimProposalCommands proposals,
                                TransactionOperations transactions, Map<Source, Mapping> mappings) {
        this.identity = identity;
        this.failures = failures;
        this.intake = intake;
        this.proposals = proposals;
        this.transactions = transactions;
        this.mappings = Map.copyOf(mappings);
        this.json = new ObjectMapper().reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    public Receipt propose(JwtAuthenticationToken authentication, UUID receiptId, long familyVersion, long skuVersion) {
        return failures.record(PimCommandFailures.Operation.PROPOSAL_SUBMIT, identity, authentication,
                () -> proposeChecked(authentication, receiptId, familyVersion, skuVersion));
    }

    private Receipt proposeChecked(JwtAuthenticationToken authentication, UUID receiptId, long familyVersion, long skuVersion) {
        if (authentication == null || !authentication.isAuthenticated() || receiptId == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() == null || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return transactions.execute(status -> {
            var staged = intake.validated(receiptId).orElseThrow(PimSupplierProposals::denied);
            var source = new Source(staged.supplierId(), staged.externalCode(), staged.categoryId());
            var mapping = mappings.get(source);
            if (mapping == null || !mapping.submitters().contains(actor)) {
                throw denied();
            }
            var target = mapping.destination();
            var versioned = new Target(target.familyId(), target.skuId(), staged.categoryId(),
                    familyVersion, skuVersion, staged.schemaVersion());
            var request = new PimProposalCommands.Request(receiptId, versioned, staged.evidenceId(),
                    attributes(staged.attributes()));
            return proposals.submitSupplier(authentication, request, new Evidence(staged.evidenceId(), "supplier-intake", receiptId));
        });
    }

    private Map<String, AttributeValue> attributes(String normalized) {
        try {
            var fields = json.readTree(normalized).fields();
            var attributes = new HashMap<String, AttributeValue>();
            while (fields.hasNext()) {
                var field = fields.next();
                var value = field.getValue().path("value");
                var unit = field.getValue().path("unit").textValue();
                var attribute = switch (value.getNodeType()) {
                    case NUMBER -> AttributeValue.ofNumber(value.numberValue(), unit);
                    case STRING -> AttributeValue.ofString(value.textValue());
                    case BOOLEAN -> AttributeValue.ofBoolean(value.booleanValue());
                    default -> throw denied();
                };
                attributes.put(field.getKey(), attribute);
            }
            return attributes;
        } catch (JsonProcessingException invalid) {
            throw denied();
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Supplier proposal is not permitted");
    }
}
