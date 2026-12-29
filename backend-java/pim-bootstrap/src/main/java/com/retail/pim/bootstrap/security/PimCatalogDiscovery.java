package com.retail.pim.bootstrap.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.config.JsonbConverters.AttributeMapConverter;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Principal;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Status;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Value;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;

/** Scoped discovery for an explicitly assembled internal client. History conveys no availability decision. */
public final class PimCatalogDiscovery {
    public record Subject(UUID familyId, UUID skuId, UUID categoryId) {}
    public record Access(Actor actor, Subject subject) {}
    public record Scope(String market, String channel) {}
    public record Grant(Set<String> fields, boolean submit, Set<Scope> history) {
        public Grant {
            fields = Set.copyOf(fields);
            history = Set.copyOf(history);
        }
    }

    public enum Advice { WAIT_FOR_REVIEW, WAIT_FOR_STEWARD, REFRESH_WORKING_CONTEXT }

    public record Working(Target target, String familyState, String skuState,
                          Map<String, Definition> definitions, Map<String, Value> values,
                          boolean proposalSubmissionGranted) {}
    public record Historical(UUID releaseId, long releaseVersion, long skuVersion, long schemaVersion,
                             Map<String, Definition> definitions, Map<String, Value> values) {}
    public record Progress(Status status, Advice advice) {}

    private final PimJwtIdentity identity;
    private final ProductRepository products;
    private final CategorySchemas schemas;
    private final CatalogReleaseHistory releases;
    private final PostgresProposalSubmissions proposals;
    private final TransactionOperations transactions;
    private final Map<Access, Grant> grants;
    private final AttributeMapConverter attributes = new AttributeMapConverter();

    public PimCatalogDiscovery(PimJwtIdentity identity, ProductRepository products, CategorySchemas schemas,
                               CatalogReleaseHistory releases, PostgresProposalSubmissions proposals,
                               TransactionOperations transactions, Map<Access, Grant> grants) {
        this.identity = identity;
        this.products = products;
        this.schemas = schemas;
        this.releases = releases;
        this.proposals = proposals;
        this.transactions = transactions;
        this.grants = Map.copyOf(grants);
    }

    public Working working(JwtAuthenticationToken authentication, Subject subject) {
        var grant = grant(actor(authentication), subject);
        return transactions.execute(transaction -> {
            var family = products.findById(subject.familyId())
                    .filter(product -> subject.categoryId().equals(product.getCategoryId()))
                    .orElseThrow(PimCatalogDiscovery::denied);
            var sku = family.getVariants().stream().filter(item -> subject.skuId().equals(item.getId()))
                    .findFirst().orElseThrow(PimCatalogDiscovery::denied);
            var schema = schemas.current(subject.categoryId()).orElseThrow(PimCatalogDiscovery::denied);
            var target = new Target(subject.familyId(), subject.skuId(), subject.categoryId(),
                    family.getVersion(), sku.getPublishedVersion(), schema.version());
            return new Working(target, family.getStatus().name(), sku.getLifecycleState().name(),
                    definitions(schema, grant), values(family.getAttributes(), sku.getAttributes(), grant), grant.submit());
        });
    }

    public Historical historical(JwtAuthenticationToken authentication, Subject subject, Scope scope, long version) {
        var grant = grant(actor(authentication), subject);
        if (scope == null || !grant.history().contains(scope)) {
            throw denied();
        }
        return transactions.execute(transaction -> {
            var release = releases.find(subject.familyId(), version)
                    .filter(item -> subject.categoryId().equals(item.categoryId())
                            && scope.market().equals(item.market()) && scope.channel().equals(item.channel()))
                    .orElseThrow(PimCatalogDiscovery::denied);
            var payload = release.payload();
            for (JsonNode sku : payload.path("members")) {
                if (subject.skuId().toString().equals(sku.path("id").asText())) {
                    var schema = schemas.find(subject.categoryId(), release.schemaVersion())
                            .orElseThrow(PimCatalogDiscovery::denied);
                    return new Historical(release.id(), release.version(), sku.path("revision").asLong(), schema.version(),
                            definitions(schema, grant), values(attributes.convertToEntityAttribute(payload.path("attributes").toString()),
                                    attributes.convertToEntityAttribute(sku.path("attributes").toString()), grant));
                }
            }
            throw denied();
        });
    }

    public Progress progress(JwtAuthenticationToken authentication, Target target, UUID proposalId) {
        var actor = actor(authentication);
        if (target == null || proposalId == null) {
            throw denied();
        }
        grant(actor, new Subject(target.familyId(), target.skuId(), target.categoryId()));
        var owner = new Principal(actor.issuer(), actor.subject(), actor.type().name());
        var status = transactions.execute(transaction ->
                proposals.status(proposalId, target, owner).orElseThrow(PimCatalogDiscovery::denied));
        var advice = switch (status) {
            case PENDING_REVIEW -> Advice.WAIT_FOR_REVIEW;
            case APPROVED -> Advice.WAIT_FOR_STEWARD;
            case REJECTED, PROMOTED -> Advice.REFRESH_WORKING_CONTEXT;
        };
        return new Progress(status, advice);
    }

    private Actor actor(JwtAuthenticationToken authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() == null || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return actor;
    }

    private Grant grant(Actor actor, Subject subject) {
        var grant = grants.get(new Access(actor, subject));
        if (grant == null) {
            throw denied();
        }
        return grant;
    }

    private static Map<String, Definition> definitions(CategorySchemas.Schema schema, Grant grant) {
        var result = new HashMap<>(schema.definitions());
        result.keySet().retainAll(grant.fields());
        return Map.copyOf(result);
    }

    private static Map<String, Value> values(Map<String, AttributeValue> family, Map<String, AttributeValue> sku, Grant grant) {
        var merged = new HashMap<>(family);
        merged.putAll(sku);
        merged.keySet().retainAll(grant.fields());
        var result = new HashMap<String, Value>();
        merged.forEach((field, value) -> result.put(field, PimProposalCommands.typed(value)));
        return Map.copyOf(result);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Catalog discovery is not permitted");
    }
}
