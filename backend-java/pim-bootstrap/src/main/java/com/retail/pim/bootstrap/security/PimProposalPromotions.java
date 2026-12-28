package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions.Reviewed;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.util.Assert;

import static com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions.conflict;

/** Opt-in PIM lab command for applying an approved proposal to a working draft SKU. */
public final class PimProposalPromotions {
    public record Grant(Actor actor, Reviewed reviewed) {}

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final PostgresProposalPromotions promotions;
    private final ProductRepository products;
    private final CategorySchemas schemas;
    private final TaxonomyReleaseReadGuard schemaGuard;
    private final ScopedPolicyPort policy;
    private final TransactionOperations transactions;
    private final Map<Grant, String> grants;

    public PimProposalPromotions(PimJwtIdentity identity, PimCommandFailures failures, PostgresProposalPromotions promotions,
                                  ProductRepository products, CategorySchemas schemas, TaxonomyReleaseReadGuard schemaGuard,
                                  ScopedPolicyPort policy, TransactionOperations transactions, Map<Grant, String> grants) {
        this.identity = identity;
        this.failures = failures;
        this.promotions = promotions;
        this.products = products;
        this.schemas = schemas;
        this.schemaGuard = schemaGuard;
        this.policy = policy;
        this.transactions = transactions;
        this.grants = Map.copyOf(grants);
        this.grants.values().forEach(version -> Assert.hasText(version, "Promotion grant version is required"));
    }

    public Receipt promote(JwtAuthenticationToken authentication, Reviewed reviewed, UUID key) {
        return failures.record(PimCommandFailures.Operation.PROPOSAL_PROMOTE, identity, authentication,
                () -> promoteChecked(authentication, reviewed, key));
    }

    private Receipt promoteChecked(JwtAuthenticationToken authentication, Reviewed reviewed, UUID key) {
        if (authentication == null || !authentication.isAuthenticated() || reviewed == null || key == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() != ActorType.HUMAN || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        String grant = grants.get(new Grant(actor, reviewed));
        if (grant == null) {
            throw denied();
        }
        return transactions.execute(status -> {
            var replay = promotions.replay(actor.issuer(), actor.subject(), key, reviewed);
            if (replay.isPresent()) {
                return replay.get();
            }
            schemaGuard.pinCurrentPolicy();
            if (!promotions.lockFamily(reviewed.target().familyId())) {
                throw conflict();
            }
            return promotions.replay(actor.issuer(), actor.subject(), key, reviewed)
                    .orElseGet(() -> apply(actor, reviewed, key, grant));
        });
    }

    private Receipt apply(Actor actor, Reviewed reviewed, UUID key, String grant) {
        var target = reviewed.target();
        var diff = promotions.approvedDiff(reviewed).orElseThrow(PostgresProposalPromotions::conflict);
        var family = products.findById(target.familyId()).orElseThrow(PostgresProposalPromotions::conflict);
        if (family.getVersion() != target.familyVersion() || !target.categoryId().equals(family.getCategoryId())
                || family.getStatus() != ProductLifecycleState.DRAFT) {
            throw conflict();
        }
        var sku = family.getVariants().stream().filter(member -> target.skuId().equals(member.getId())
                        && target.skuVersion() == member.getPublishedVersion()
                        && member.getLifecycleState() == VariantLifecycleState.SKU_DRAFT)
                .findFirst().orElseThrow(PostgresProposalPromotions::conflict);
        var facts = new HashMap<>(family.getAttributes());
        facts.putAll(sku.getAttributes());
        facts.putAll(diff);
        var values = new HashMap<String, CategorySchemas.Value>();
        facts.forEach((field, value) -> values.put(field, PimProposalCommands.typed(value)));
        if (!schemas.validateCurrent(target.categoryId(), target.schemaVersion(), values).isEmpty()) {
            throw conflict();
        }
        var assessment = policy.assess(new ScopedPolicyPort.Request(ScopedPolicyPort.Kind.REVISION,
                target.familyId(), reviewed.proposalId(), target.categoryId(), target.familyVersion(), target.skuId(),
                target.skuVersion(), reviewed.market(), reviewed.channel(), facts));
        if (assessment.outcome() != ScopedPolicyPort.Outcome.PASS || assessment.id() == null) {
            throw conflict();
        }
        sku.applyAttributes(diff);
        var saved = products.save(family);
        return promotions.record(reviewed, actor.issuer(), actor.subject(), key, grant, assessment.id(), saved.getVersion());
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Proposal promotion is not permitted");
    }
}
