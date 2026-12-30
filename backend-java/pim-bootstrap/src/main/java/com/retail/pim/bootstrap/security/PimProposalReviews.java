package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Outcome;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.PriorField;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.PriorSource;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ReviewSubject;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ReviewReceipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.util.Assert;

/** Opt-in lab adapter for attributable decisions. The operator supplies exact per-proposal grants. */
public final class PimProposalReviews {
    public record Request(UUID proposalId, Target target, UUID evidenceId, Outcome outcome) {}

    public record Grant(Actor reviewer, Request decision) {}

    public record FieldPolicy(String version, Set<String> fields) {
        public FieldPolicy {
            Assert.hasText(version, "Review grant policy version is required");
            fields = Set.copyOf(fields);
        }
    }

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final ProductLifecycleService catalog;
    private final CategorySchemas schemas;
    private final TaxonomyReleaseReadGuard schemaGuard;
    private final PostgresProposalSubmissions proposals;
    private final TransactionOperations transactions;
    private final Map<Grant, FieldPolicy> policies;

    public PimProposalReviews(PimJwtIdentity identity, PimCommandFailures failures, ProductLifecycleService catalog, CategorySchemas schemas,
                              TaxonomyReleaseReadGuard schemaGuard, PostgresProposalSubmissions proposals,
                              TransactionOperations transactions, Map<Grant, FieldPolicy> policies) {
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.catalog = catalog;
        this.schemas = schemas;
        this.schemaGuard = schemaGuard;
        this.proposals = proposals;
        this.transactions = transactions;
        this.policies = Map.copyOf(policies);
    }

    public ReviewReceipt decide(JwtAuthenticationToken authentication, Request request) {
        return failures.record(PimCommandFailures.Operation.PROPOSAL_REVIEW, identity, authentication,
                () -> decideChecked(authentication, request));
    }

    private ReviewReceipt decideChecked(JwtAuthenticationToken authentication, Request request) {
        if (authentication == null || !authentication.isAuthenticated() || request == null
                || request.proposalId() == null || request.target() == null || request.evidenceId() == null
                || request.outcome() == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() != ActorType.HUMAN || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        FieldPolicy policy = policies.get(new Grant(actor, request));
        if (policy == null) {
            throw denied();
        }
        return transactions.execute(status -> record(actor, request, policy));
    }

    private ReviewReceipt record(Actor reviewer, Request request, FieldPolicy policy) {
        var stored = proposals.reviewSubject(request.proposalId()).orElseThrow(PimProposalReviews::denied);
        if (!stored.target().equals(request.target()) || !stored.evidenceId().equals(request.evidenceId())
                || !policy.fields().containsAll(stored.fields())
                || (reviewer.issuer().equals(stored.submitter().issuer())
                    && reviewer.subject().equals(stored.submitter().subject()))) {
            throw denied();
        }
        var priorFields = captureCurrent(stored);
        return proposals.recordReview(request.proposalId(), reviewer.issuer(), reviewer.subject(), request.outcome(),
                policy.version(), priorFields);
    }

    private Map<String, PriorField> captureCurrent(ReviewSubject submission) {
        Target target = submission.target();
        schemaGuard.pinCurrentPolicy();
        if (!proposals.pinFamily(target.familyId())) {
            throw new PostgresProposalSubmissions.ProposalConflict("Proposal review target changed");
        }
        var family = catalog.getProductById(target.familyId());
        var member = family.getVariants().stream().filter(sku -> sku.getId().equals(target.skuId())
                && sku.getPublishedVersion() == target.skuVersion()).findFirst().orElse(null);
        boolean currentSchema = schemas.current(target.categoryId())
                .filter(schema -> schema.version() == target.schemaVersion()).isPresent();
        if (!target.categoryId().equals(family.getCategoryId()) || family.getVersion() != target.familyVersion()
                || member == null || !currentSchema) {
            throw new PostgresProposalSubmissions.ProposalConflict("Proposal review target changed");
        }
        var prior = new HashMap<String, PriorField>();
        var skuValues = member.getAttributes();
        var familyValues = family.getAttributes();
        for (String field : submission.fields()) {
            if (skuValues.containsKey(field)) {
                prior.put(field, new PriorField(PriorSource.SKU, skuValues.get(field)));
            } else if (familyValues.containsKey(field)) {
                prior.put(field, new PriorField(PriorSource.FAMILY, familyValues.get(field)));
            } else {
                prior.put(field, new PriorField(PriorSource.ABSENT, null));
            }
        }
        return prior;
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Proposal review is not permitted");
    }
}
