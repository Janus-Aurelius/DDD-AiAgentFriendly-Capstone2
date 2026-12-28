package com.retail.pim.bootstrap.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Quarantine;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Submission;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;

/** Opt-in PIM lab command for staging supplier assertions and evidence. */
public final class PimSupplierIntake {
    public record Grant(Actor actor, UUID supplierId, UUID categoryId, Set<UUID> evidenceIds) {
        public Grant {
            evidenceIds = Set.copyOf(evidenceIds);
        }
    }

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final PostgresSupplierIntake submissions;
    private final CategorySchemas schemas;
    private final TaxonomyReleaseReadGuard schemaGuard;
    private final TransactionOperations transactions;
    private final ObjectReader json;
    private final Set<Grant> grants;

    public PimSupplierIntake(PimJwtIdentity identity, PimCommandFailures failures, PostgresSupplierIntake submissions,
                             CategorySchemas schemas, TaxonomyReleaseReadGuard schemaGuard,
                             TransactionOperations transactions, ObjectMapper json, Set<Grant> grants) {
        this.identity = identity;
        this.failures = failures;
        this.submissions = submissions;
        this.schemas = schemas;
        this.schemaGuard = schemaGuard;
        this.transactions = transactions;
        this.json = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.grants = Set.copyOf(grants);
    }

    public Receipt stage(JwtAuthenticationToken authentication, Submission input) {
        return failures.record(PimCommandFailures.Operation.SUPPLIER_STAGE, identity, authentication,
                () -> stageChecked(authentication, input));
    }

    private Receipt stageChecked(JwtAuthenticationToken authentication, Submission input) {
        if (authentication == null || !authentication.isAuthenticated() || input == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() != ActorType.MACHINE || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        var scope = grants.stream().filter(grant -> grant.actor().equals(actor)
                && grant.supplierId().equals(input.supplierId()) && grant.categoryId().equals(input.categoryId())).toList();
        if (scope.isEmpty()) {
            throw denied();
        }
        if (input.key() == null || input.externalCode() == null || input.externalCode().isBlank()
                || input.externalCode().length() > 128 || input.schemaVersion() < 1 || input.rawPayload() == null
                || input.rawPayload().getBytes(StandardCharsets.UTF_8).length > 65_536) {
            throw new DomainException("Invalid supplier submission envelope");
        }
        boolean evidenceAllowed = input.evidenceId() != null && scope.stream()
                .anyMatch(grant -> grant.evidenceIds().contains(input.evidenceId()));
        return transactions.execute(status -> submissions.replay(input)
                .orElseGet(() -> stageNew(input, actor, evidenceAllowed)));
    }

    private Receipt stageNew(Submission input, Actor actor, boolean evidenceAllowed) {
        if (input.correctsId() != null && !submissions.isCorrectionOfQuarantinedSubmission(input)) {
            throw denied();
        }
        if (!evidenceAllowed) {
            return quarantine(input, actor, Quarantine.EVIDENCE);
        }
        JsonNode attributes;
        try {
            JsonNode payload = json.readTree(input.rawPayload());
            if (payload == null || !payload.isObject() || payload.size() != 1 || !payload.path("attributes").isObject()) {
                return quarantine(input, actor, Quarantine.MALFORMED);
            }
            attributes = payload.get("attributes");
        } catch (JsonProcessingException failure) {
            return quarantine(input, actor, Quarantine.MALFORMED);
        }
        var values = new HashMap<String, CategorySchemas.Value>();
        var fields = attributes.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            var body = field.getValue();
            var value = body.path("value");
            var unit = body.path("unit");
            if (!body.isObject() || body.size() != (unit.isMissingNode() ? 1 : 2)
                    || !(value.isNumber() || value.isBoolean() || value.isTextual())
                    || !(unit.isMissingNode() || unit.isNull() || unit.isTextual())) {
                return quarantine(input, actor, Quarantine.MALFORMED);
            }
            Object raw = value.isNumber() ? value.numberValue() : value.isBoolean() ? value.booleanValue() : value.textValue();
            values.put(field.getKey(), new CategorySchemas.Value(raw, unit.textValue()));
        }
        schemaGuard.pinCurrentPolicy();
        if (!schemas.validateCurrent(input.categoryId(), input.schemaVersion(), values).isEmpty()) {
            return quarantine(input, actor, Quarantine.SCHEMA);
        }
        return submissions.append(input, actor.issuer(), actor.subject(), attributes, null);
    }

    private Receipt quarantine(Submission input, Actor actor, Quarantine reason) {
        return submissions.append(input, actor.issuer(), actor.subject(), null, reason);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Supplier staging is not permitted");
    }
}
