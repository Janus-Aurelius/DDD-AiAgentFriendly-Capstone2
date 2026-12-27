package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.shared.exceptions.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Updates the legacy SKU hold and derived family restriction in one aggregate transaction. */
@Service
public class VariantStateManagementService {

    private final ProductRepository productRepository;

    public VariantStateManagementService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Transactional
    public Variant suspendVariant(String sku, String reason) {
        String hold = requireReason(reason);
        ProductFamily family = loadFamily(sku);
        Variant variant = requireVariant(family, sku);
        if (variant.getLifecycleState() == VariantLifecycleState.SKU_SUSPENDED
                && variant.getActiveSuspensionReasons().isEmpty()) {
            throw new DomainException("Suspended variant requires reason reconciliation");
        }
        variant.transitionTo(VariantLifecycleState.SKU_SUSPENDED);
        variant.addSuspensionReason(hold);
        return saveHoldChange(family, sku);
    }

    @Transactional
    public Variant restoreVariant(String sku, String reason) {
        String hold = requireReason(reason);
        ProductFamily family = loadFamily(sku);
        Variant variant = requireVariant(family, sku);
        if (!variant.getActiveSuspensionReasons().contains(hold)) {
            return variant;
        }

        variant.removeSuspensionReason(hold);
        if (variant.getLifecycleState() == VariantLifecycleState.SKU_SUSPENDED
                && variant.getActiveSuspensionReasons().isEmpty()) {
            variant.transitionTo(VariantLifecycleState.SKU_ACTIVE);
        }
        return saveHoldChange(family, sku);
    }

    private ProductFamily loadFamily(String sku) {
        return productRepository.findBySku(sku)
                .orElseThrow(() -> new DomainException("Product family not found for variant SKU: " + sku));
    }

    private static Variant requireVariant(ProductFamily family, String sku) {
        Variant variant = family.getVariantBySku(sku);
        if (variant == null) {
            throw new DomainException("Variant not found for SKU: " + sku);
        }
        return variant;
    }

    private Variant saveHoldChange(ProductFamily family, String sku) {
        if (!family.hasUnexplainedSuspension()) {
            family.evaluateVariantCount(family.countActiveVariants());
        }
        return requireVariant(productRepository.save(family), sku);
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new DomainException("Suspension reason cannot be empty");
        }
        return reason.trim();
    }
}
