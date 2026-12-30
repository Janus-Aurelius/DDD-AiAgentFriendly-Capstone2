package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.application.commands.PublishProductCommand;
import com.retail.pim.catalog.application.ports.ReleaseRestrictionGuard;
import com.retail.pim.catalog.application.compliance.UomPrerequisiteValidator;
import com.retail.pim.catalog.domain.compliance.CategoryCompliancePolicy;
import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.persistence.OutboxEventPublisher;
import com.retail.pim.catalog.domain.service.PublishabilityGate;
import com.retail.pim.catalog.domain.service.SkuActivationEvidence;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.shared.domain.DomainEvent;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.shared.exceptions.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Set;
import org.springframework.dao.OptimisticLockingFailureException;

/**
 * Application Orchestration Service: Manages ProductFamily lifecycle transitions.
 * Enforces transactional boundaries between Aggregate Root, PostgreSQL repository,
 * and Transactional Outbox event publishing.
 *
 * Hardened with:
 * 1. Decoupled Category Compliance Policies.
 * 2. Shadow Versioning draft revision lifecycle.
 * 3. Supplier delta merging on re-import.
 */
@Service
@Transactional
public class ProductLifecycleService {

    private final ProductRepository productRepository;
    private final OutboxEventPublisher outboxPublisher;
    private final ApplicationEventPublisher eventPublisher;
    private final PublishabilityGate publishabilityGate;
    private final CategoryCompliancePolicy compliancePolicy;
    private final UomPrerequisiteValidator uomPrerequisites;
    private final Optional<SkuActivationEvidence> activationEvidence;
    private Optional<ReleaseRestrictionGuard> restrictionGuard = Optional.empty();

    public ProductLifecycleService(ProductRepository productRepository,
                                  OutboxEventPublisher outboxPublisher,
                                  ApplicationEventPublisher eventPublisher,
                                  @Autowired(required = false) PublishabilityGate publishabilityGate,
                                  CategoryCompliancePolicy compliancePolicy,
                                  UomPrerequisiteValidator uomPrerequisites,
                                  Optional<SkuActivationEvidence> activationEvidence) {
        this.productRepository = productRepository;
        this.outboxPublisher = outboxPublisher;
        this.eventPublisher = eventPublisher;
        this.publishabilityGate = publishabilityGate;
        this.compliancePolicy = compliancePolicy;
        this.uomPrerequisites = uomPrerequisites;
        this.activationEvidence = activationEvidence;
    }

    private CatalogReleaseRecorder releaseRecorder;

    @Autowired
    void configureReleaseRecorder(CatalogReleaseRecorder recorder) {
        releaseRecorder = recorder;
    }

    private Optional<ScopedPolicyChecks> scopedPolicy = Optional.empty();

    @Autowired
    void configureScopedPolicy(ScopedPolicyChecks checks, @Value("${pim.recovery.scoped-policy:false}") boolean enabled) {
        scopedPolicy = enabled ? Optional.of(checks) : Optional.empty();
    }

    @Autowired
    void configureRestrictionGuard(Optional<ReleaseRestrictionGuard> guard) {
        this.restrictionGuard = guard;
    }

    /**
     * Use Case: Instantiates a new ProductFamily aggregate in DRAFT state.
     * Invoked when external VendorItemApprovedForCore Kafka events are received or manual draft is submitted.
     */
    public ProductFamily createDraftProduct(CreateDraftProductCommand command) {
        if (productRepository.existsByCode(command.code())) {
            throw new DomainException(String.format("Product with code '%s' already exists", command.code()));
        }

        ProductFamily draftProduct = ProductFamily.createDraft(
                command.code(),
                command.name(),
                command.description(),
                command.categoryId(),
                command.attributes()
        );

        ProductFamily saved = productRepository.save(draftProduct);
        dispatchDomainEvents(draftProduct);
        return saved;
    }

    /**
     * Use Case: Transitions aggregate from DRAFT -> ENRICHED.
     * Validates localized marketing descriptions presence.
     */
    public ProductFamily enrichProduct(UUID productId, Map<String, String> localizedDescriptions,
                                       Map<String, AttributeValue> attributes) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        product.enrich(localizedDescriptions, attributes);

        ProductFamily saved = productRepository.save(product);
        dispatchDomainEvents(product);
        return saved;
    }

    /**
     * Use Case: Updates attributes on an existing ProductFamily aggregate.
     */
    public ProductFamily updateProductAttributes(UUID productId, Map<String, AttributeValue> attributes) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        if (attributes != null) {
            attributes.forEach(product::setAttribute);
        }

        ProductFamily saved = productRepository.save(product);
        dispatchDomainEvents(product);
        return saved;
    }

    ProductFamily editAuthorizedDraft(UUID familyId, Set<UUID> categories, long expectedVersion,
                                      Map<String, AttributeValue> fields) {
        ProductFamily draft = productRepository.findById(familyId)
                .filter(product -> categories.contains(product.getCategoryId()))
                .orElseThrow(() -> new DraftTargetUnavailable());
        if (draft.getVersion() != expectedVersion) {
            throw new OptimisticLockingFailureException("Draft version changed");
        }
        if (draft.getStatus() != ProductLifecycleState.DRAFT) {
            throw new DomainException("Only a working draft may be edited");
        }
        fields.forEach(draft::setAttribute);
        ProductFamily saved = productRepository.save(draft);
        dispatchDomainEvents(draft);
        return saved;
    }

    /** Generic outcome for missing or out-of-scope draft targets. */
    public static final class DraftTargetUnavailable extends DomainException {
        public DraftTargetUnavailable() {
            super("Draft target is unavailable");
        }
    }

    /**
     * Use Case: Transitions aggregate from ENRICHED -> APPROVED.
     * Evaluates decoupled regulatory compliance policy and updates variant availability.
     */
    public ProductFamily approveProduct(UUID productId) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        product.approve(this.compliancePolicy);

        ProductFamily saved = productRepository.save(product);
        dispatchDomainEvents(product);
        return saved;
    }

    /**
     * Use Case: Transitions aggregate from APPROVED -> PUBLISHED.
     * Enforces primary image on publishable SKUs and writes ProductPublished domain event to Outbox table.
     */
    public ProductFamily publishProduct(PublishProductCommand command) {
        return publish(command, null).family();
    }

    /** For internal use by an assembly that authorized the publisher for this scope. */
    public CatalogReleaseHistory.Release publishReviewed(UUID familyId, String market, String channel, Publisher publisher) {
        java.util.Objects.requireNonNull(publisher);
        if (scopedPolicy.isEmpty() || restrictionGuard.isEmpty() || releaseRecorder == null) {
            throw new DomainException("Guarded release history is unavailable");
        }
        return publish(new PublishProductCommand(familyId, market, channel, publisher.subject()), publisher).release();
    }

    private record Publication(ProductFamily family, CatalogReleaseHistory.Release release) {}

    private Publication publish(PublishProductCommand command, Publisher publisher) {
        restrictionGuard.ifPresent(guard -> {
            if (scopedPolicy.isPresent()) {
                guard.requireReleaseWithFreshAssessment(command.productId(), command.targetLocale(), command.targetChannel());
            } else {
                guard.requireReleasePermitted(command.productId(), command.targetLocale(), command.targetChannel());
            }
        });
        if (scopedPolicy.isPresent() && restrictionGuard.isEmpty()) {
            throw new DomainException("Release restriction guard is unavailable");
        }
        ProductFamily product = productRepository.findById(command.productId())
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", command.productId()));

        // Compatibility gate for legacy diagnostic assemblies.
        if (scopedPolicy.isEmpty() && publishabilityGate != null) {
            String locale = command.targetLocale();
            String channel = command.targetChannel();
            if (!publishabilityGate.canPublish(product, locale, channel)) {
                List<String> blockers = publishabilityGate.getBlockingViolations(product, locale, channel);
                throw new DomainException(String.format(
                        "Cannot publish product '%s' for target [%s / %s]: %d blocking compliance violation(s) present: %s",
                        product.getCode(), locale, channel, blockers.size(), String.join("; ", blockers)
                ));
            }
        }

        activateReviewedSkus(product, command);
        var evidence = scopedPolicy.map(checks ->
                checks.requireReleaseCandidates(product, command.targetLocale(), command.targetChannel())).orElseGet(Map::of);
        product.publish();

        ProductFamily saved = productRepository.save(product);
        var release = publisher == null ? null : releaseRecorder.record(product, evidence,
                command.targetLocale(), command.targetChannel(), publisher);
        dispatchDomainEvents(product);

        return new Publication(saved, release);
    }

    private void activateReviewedSkus(ProductFamily product, PublishProductCommand command) {
        if (activationEvidence.isEmpty() || publishabilityGate == null
                || product.getStatus() != ProductLifecycleState.APPROVED
                || !product.getActiveSuspensionReasons().isEmpty()) {
            return;
        }

        for (Variant variant : product.getVariants()) {
            if (variant.getLifecycleState() != VariantLifecycleState.SKU_IN_REVIEW
                    || !variant.getActiveSuspensionReasons().isEmpty()
                    || !variant.getSuspendedComponents().isEmpty()
                    || !variant.isRegionallyCompliant(command.targetLocale())) {
                continue;
            }
            var target = new SkuActivationEvidence.Target(product.getId(), variant.getId(), product.getVersion(),
                    product.getRevisionNumber(), command.targetLocale(), command.targetChannel());
            var evidence = activationEvidence.get().findFor(target);
            if (evidence.isEmpty()) {
                continue;
            }
            var assessment = evidence.get();
            boolean verifiedImage = variant.getDigitalAssets().stream()
                    .anyMatch(asset -> asset.isPrimaryImage() && asset.getType() == DigitalAsset.AssetType.IMAGE
                            && asset.getId().equals(assessment.verifiedPrimaryAssetId()));
            if (assessment.hasBlockingViolations() || !Double.isFinite(assessment.complianceScore())
                    || assessment.complianceScore() < 85.0 || assessment.complianceScore() > 100.0 || !verifiedImage) {
                continue;
            }

            uomPrerequisites.validateReviewPrerequisites(variant);
            variant.transitionTo(VariantLifecycleState.SKU_ACTIVE);
        }
    }

    /**
     * Use Case (Shadow Versioning): Starts an in-place draft revision on an already PUBLISHED product.
     * Live storefront listings continue serving the publishedSnapshot without unpublishing!
     */
    public ProductFamily startDraftRevision(UUID productId) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        product.startDraftRevision();

        ProductFamily saved = productRepository.save(product);
        dispatchDomainEvents(product);
        return saved;
    }

    /**
     * Use Case (Supplier Re-import / Delta Merge): Merges updated specifications from vendor
     * without overwriting internal merchandising descriptions.
     */
    public ProductFamily mergeSupplierUpdate(String code, Map<String, AttributeValue> attributes, String description) {
        ProductFamily product = productRepository.findByCode(code)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", code));

        product.mergeSupplierDelta(attributes, description);

        ProductFamily saved = productRepository.save(product);
        dispatchDomainEvents(product);
        return saved;
    }

    /**
     * Use Case: Attaches a physical SKU Variant to an existing ProductFamily aggregate.
     */
    public ProductFamily addVariant(UUID productId, Variant variant) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        product.addVariant(variant);

        return productRepository.save(product);
    }

    public ProductFamily submitSkuForReview(UUID productId, String sku) {
        ProductFamily family = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));
        if (family.getLifecycleState() == FamilyLifecycleState.FAMILY_ARCHIVED
                || (family.getStatus() != ProductLifecycleState.DRAFT
                    && family.getStatus() != ProductLifecycleState.ENRICHED)) {
            throw new DomainException("SKU review submission requires a working family revision");
        }
        Variant variant = family.getVariantBySku(sku);
        if (variant == null) {
            throw new ResourceNotFoundException("SKU", sku);
        }
        if (variant.getLifecycleState() != VariantLifecycleState.SKU_DRAFT) {
            throw new DomainException("Only a draft SKU can be submitted for initial review");
        }

        uomPrerequisites.validateReviewPrerequisites(variant);
        variant.transitionTo(VariantLifecycleState.SKU_IN_REVIEW);
        return productRepository.save(family);
    }

    @Transactional(readOnly = true)
    public ProductFamily getProductById(UUID productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));
    }

    @Transactional(readOnly = true)
    public List<ProductFamily> listProducts(int page, int size) {
        return productRepository.findAll(page, size);
    }

    private void dispatchDomainEvents(ProductFamily aggregate) {
        List<DomainEvent> events = aggregate.getDomainEvents();
        if (events == null || events.isEmpty()) {
            return;
        }

        if (outboxPublisher != null) {
            outboxPublisher.publishEvents(events);
        }

        if (eventPublisher != null) {
            for (DomainEvent event : events) {
                eventPublisher.publishEvent(event);
            }
        }

        aggregate.clearDomainEvents();
    }

}
