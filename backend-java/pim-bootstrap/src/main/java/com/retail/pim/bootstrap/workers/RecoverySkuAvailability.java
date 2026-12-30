package com.retail.pim.bootstrap.workers;

import com.fasterxml.jackson.databind.JsonNode;
import com.retail.pim.catalog.application.facades.CatalogHoldTargetFacts;
import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.PublishedSkuQuery;
import com.retail.pim.catalog.domain.repository.BundleComponentRepository;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.compliance.application.facades.ScopedPolicyAssessment;
import com.retail.pim.compliance.application.facades.ScopedPolicyAssessment.ReleasedMember;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.application.projections.RecoveryChannelProjection;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal PIM eligibility for explicitly selected simple SKUs, before any commercial availability checks. */
public final class RecoverySkuAvailability {
    public record Target(UUID familyId, UUID skuId) {}
    public enum Eligibility { ELIGIBLE, UNAVAILABLE }

    private final RecoveryChannelProjection projection;
    private final CatalogHoldTargetFacts catalogLock;
    private final CatalogRecoveryJournal stream;
    private final CatalogReleaseHistory history;
    private final PublishedSkuQuery visibility;
    private final ProductRepository products;
    private final BundleComponentRepository bundles;
    private final ScopedPolicyAssessment policy;
    private final TransactionTemplate transaction;
    private final Set<Target> simpleSkuScope;

    public RecoverySkuAvailability(RecoveryChannelProjection projection, CatalogHoldTargetFacts catalogLock,
                                   CatalogRecoveryJournal stream, CatalogReleaseHistory history,
                                   PublishedSkuQuery visibility, ProductRepository products,
                                   BundleComponentRepository bundles, ScopedPolicyAssessment policy,
                                   PlatformTransactionManager manager, Set<Target> simpleSkuScope) {
        this.projection = projection;
        this.catalogLock = catalogLock;
        this.stream = stream;
        this.history = history;
        this.visibility = visibility;
        this.products = products;
        this.bundles = bundles;
        this.policy = policy;
        this.simpleSkuScope = Set.copyOf(simpleSkuScope);
        this.transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(2);
    }

    public Eligibility check(Target target, String market, String channel) {
        if (target == null || !simpleSkuScope.contains(target) || !"VN".equals(market) || !"ONLINE".equals(channel)) {
            return Eligibility.UNAVAILABLE;
        }
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> isEligible(target, market, channel, false)))
                    ? Eligibility.ELIGIBLE : Eligibility.UNAVAILABLE;
        } catch (DataAccessException | TransactionException | DomainException | IllegalArgumentException unavailable) {
            return Eligibility.UNAVAILABLE;
        }
    }

    boolean isEligible(Target target, String market, String channel, boolean bundle) {
        UUID family = target.familyId();
        UUID sku = target.skuId();
        if (!catalogLock.lockFamily(family)) {
            return false;
        }
        var view = projection.find(family, sku);
        if (view.state() != RecoveryChannelProjection.State.RELEASED || view.member() == null
                || view.cursor() != stream.currentSequence(family)) {
            return false;
        }
        var member = view.member();
        var release = history.current(family, market, channel).orElse(null);
        if (release == null || !release.id().equals(member.releaseId()) || release.version() != member.releaseVersion()
                || bundle == bundles.findComponentSkusByBundleVariantId(sku).isEmpty()) {
            return false;
        }
        boolean currentSku = products.findById(family).flatMap(product -> product.getVariants().stream()
                .filter(item -> sku.equals(item.getId()) && member.sku().equals(item.getSku())
                        && item.getPublishedVersion() == member.contentRevision()).findFirst()).isPresent();
        if (!currentSku || visibility.find(member.sku())
                .filter(result -> "PUBLISHED".equals(result.status()) && family.equals(result.productId())).isEmpty()) {
            return false;
        }
        for (JsonNode recorded : release.payload().path("members")) {
            if (sku.toString().equals(recorded.path("id").asText()) && member.sku().equals(recorded.path("sku").asText())
                    && member.contentRevision() == recorded.path("revision").longValue()
                    && recorded.path("decisionId").isTextual()) {
                return policy.isCurrent(new ReleasedMember(UUID.fromString(recorded.path("decisionId").asText()),
                        family, release.categoryId(), sku, member.contentRevision(), release.schemaVersion(), market, channel));
            }
        }
        return false;
    }
}
