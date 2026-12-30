package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Evidence;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Principal;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Submission;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;

/** Explicitly assembled for the isolated PIM lab using operator-owned grants and evidence fixtures. */
public final class PimProposalCommands {
    public record Grant(Actor actor, UUID familyId, UUID skuId, UUID categoryId, Set<String> fields) {
        public Grant {
            fields = Set.copyOf(fields);
        }
    }

    public record EvidenceBinding(Actor actor, UUID familyId, UUID skuId, Evidence evidence) {}

    public record Request(UUID key, Target target, UUID evidenceId, Map<String, AttributeValue> diff,
                          BigDecimal confidence) {
        public Request(UUID key, Target target, UUID evidenceId, Map<String, AttributeValue> diff) {
            this(key, target, evidenceId, diff, null);
        }

        public Request {
            diff = Map.copyOf(diff);
        }
    }

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final ProductLifecycleService catalog;
    private final CategorySchemas schemas;
    private final TaxonomyReleaseReadGuard schemaGuard;
    private final PostgresProposalSubmissions proposals;
    private final TransactionOperations transactions;
    private final Set<Grant> grants;
    private final Set<EvidenceBinding> evidence;

    public PimProposalCommands(PimJwtIdentity identity, PimCommandFailures failures, ProductLifecycleService catalog, CategorySchemas schemas,
                               TaxonomyReleaseReadGuard schemaGuard, PostgresProposalSubmissions proposals,
                               TransactionOperations transactions, Set<Grant> grants, Set<EvidenceBinding> evidence) {
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.catalog = catalog;
        this.schemas = schemas;
        this.schemaGuard = schemaGuard;
        this.proposals = proposals;
        this.transactions = transactions;
        this.grants = Set.copyOf(grants);
        this.evidence = Set.copyOf(evidence);
    }

    public Receipt submit(JwtAuthenticationToken authentication, Request request) {
        return failures.record(PimCommandFailures.Operation.PROPOSAL_SUBMIT, identity, authentication,
                () -> submitChecked(authentication, request, null));
    }

    Receipt submitSupplier(JwtAuthenticationToken authentication, Request request, Evidence trustedEvidence) {
        return submitChecked(authentication, request, java.util.Objects.requireNonNull(trustedEvidence));
    }

    private Receipt submitChecked(JwtAuthenticationToken authentication, Request request, Evidence trustedEvidence) {
        if (authentication == null || !authentication.isAuthenticated() || request == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() == null || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        var target = request.target();
        if (request.key() == null || target == null || request.diff().isEmpty()
                || grants.stream().noneMatch(grant -> grant.actor().equals(actor)
                        && grant.familyId().equals(target.familyId()) && grant.skuId().equals(target.skuId())
                        && grant.categoryId().equals(target.categoryId()) && grant.fields().containsAll(request.diff().keySet()))) {
            throw denied();
        }
        var bindings = trustedEvidence == null ? evidence.stream().filter(binding -> binding.actor().equals(actor)
                        && binding.familyId().equals(target.familyId()) && binding.skuId().equals(target.skuId())
                        && binding.evidence().id().equals(request.evidenceId()))
                .map(EvidenceBinding::evidence).limit(2).toList() : java.util.List.of(trustedEvidence);
        if (bindings.size() != 1) {
            throw denied();
        }
        BigDecimal confidence = request.confidence();
        if (confidence != null && (confidence.signum() < 0 || confidence.compareTo(BigDecimal.ONE) > 0)) {
            throw new DomainException("Proposal confidence must be between zero and one");
        }

        var submission = new Submission(new Principal(actor.issuer(), actor.subject(), actor.type().name()),
                request.key(), target, bindings.get(0), request.diff(), confidence);
        return transactions.execute(status -> proposals.replay(submission).orElseGet(() -> validateAndStore(submission)));
    }

    private Receipt validateAndStore(Submission submission) {
        var target = submission.target();
        schemaGuard.pinCurrentPolicy();
        if (!proposals.pinFamily(target.familyId())) {
            throw denied();
        }
        var family = catalog.getProductById(target.familyId());
        if (!family.getCategoryId().equals(target.categoryId())) {
            throw denied();
        }
        var member = family.getVariants().stream().filter(sku -> sku.getId().equals(target.skuId()))
                .findFirst().orElseThrow(PimProposalCommands::denied);
        if (family.getVersion() != target.familyVersion() || member.getPublishedVersion() != target.skuVersion()) {
            throw new PostgresProposalSubmissions.ProposalConflict("Proposal base content changed");
        }

        var prospective = new HashMap<>(family.getAttributes());
        prospective.putAll(member.getAttributes());
        prospective.putAll(submission.diff());
        var values = new HashMap<String, CategorySchemas.Value>();
        prospective.forEach((field, value) -> values.put(field, typed(value)));
        if (!schemas.validateCurrent(target.categoryId(), target.schemaVersion(), values).isEmpty()) {
            throw new DomainException("Proposal attributes do not match the current category schema");
        }
        return proposals.append(submission);
    }

    static CategorySchemas.Value typed(AttributeValue attribute) {
        var value = attribute.getValue();
        boolean supported = switch (attribute.getType()) {
            case STRING -> value instanceof String;
            case NUMBER -> value instanceof Number;
            case BOOLEAN -> value instanceof Boolean;
            case JSON, LOCALIZED_STRING -> false;
        };
        if (!supported) {
            throw new DomainException("Proposal attributes do not match the current category schema");
        }
        return new CategorySchemas.Value(value, attribute.getUnit());
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Proposal submission is not permitted");
    }
}
