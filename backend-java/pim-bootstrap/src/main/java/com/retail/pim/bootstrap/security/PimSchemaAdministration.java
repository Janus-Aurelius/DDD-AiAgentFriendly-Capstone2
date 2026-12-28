package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.infrastructure.persistence.PostgresSchemaPublishAudit;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.util.Assert;

/** Opt-in lab boundary for a Taxonomy steward's schema publication grant. */
public final class PimSchemaAdministration {
    public record Grant(Actor steward, UUID categoryId) {}

    public record Receipt(UUID decisionId, long version) {}

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final CategorySchemaService schemas;
    private final PostgresSchemaPublishAudit audit;
    private final TransactionOperations transactions;
    private final Map<Grant, String> grants;

    public PimSchemaAdministration(PimJwtIdentity identity, PimCommandFailures failures, CategorySchemaService schemas,
                                   PostgresSchemaPublishAudit audit, TransactionOperations transactions,
                                   Map<Grant, String> grants) {
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.schemas = schemas;
        this.audit = audit;
        this.transactions = transactions;
        this.grants = Map.copyOf(grants);
        this.grants.values().forEach(policy -> Assert.hasText(policy, "Schema grant policy version is required"));
    }

    public Receipt publish(JwtAuthenticationToken authentication, UUID categoryId, long expectedVersion,
                           Map<String, Definition> definitions) {
        return failures.record(PimCommandFailures.Operation.SCHEMA_PUBLISH, identity, authentication,
                () -> publishChecked(authentication, categoryId, expectedVersion, definitions));
    }

    private Receipt publishChecked(JwtAuthenticationToken authentication, UUID categoryId, long expectedVersion,
                           Map<String, Definition> definitions) {
        if (authentication == null || !authentication.isAuthenticated() || categoryId == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() != ActorType.HUMAN || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        String policy = grants.get(new Grant(actor, categoryId));
        if (policy == null) {
            throw denied();
        }
        var fields = Map.copyOf(definitions);
        return transactions.execute(status -> {
            var schema = schemas.publish(categoryId, expectedVersion, fields);
            return new Receipt(audit.record(categoryId, actor.issuer(), actor.subject(), policy,
                    expectedVersion, schema.version()), schema.version());
        });
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Schema publication is not permitted");
    }
}
