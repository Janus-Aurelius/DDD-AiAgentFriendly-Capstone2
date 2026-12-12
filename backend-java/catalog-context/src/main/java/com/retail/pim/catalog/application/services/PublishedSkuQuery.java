package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantAvailabilityStatus;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PublishedSkuQuery {

    private final ProductRepository products;

    public PublishedSkuQuery(ProductRepository products) {
        this.products = products;
    }

    @Transactional(readOnly = true)
    public Optional<PublishedSku> find(String sku) {
        return products.findBySku(sku).map(family -> {
            var variant = family.getVariantBySku(sku);
            var snapshot = family.getPublishedSnapshot();
            Instant now = Instant.now();
            if (variant == null || snapshot == null
                    || !(snapshot.get("publishedSkus") instanceof Collection<?> publishedSkus)
                    || !publishedSkus.contains(sku)
                    || family.getLifecycleState() != FamilyLifecycleState.FAMILY_PUBLISHED
                    || !family.getActiveSuspensionReasons().isEmpty()
                    || !variant.isActive()
                    || variant.getAvailabilityStatus() == VariantAvailabilityStatus.DISCONTINUED
                    || (variant.getLifecycleState() != VariantLifecycleState.SKU_ACTIVE
                        && variant.getLifecycleState() != VariantLifecycleState.SKU_DRAFT)
                    || !variant.getActiveSuspensionReasons().isEmpty()
                    || !variant.getSuspendedComponents().isEmpty()
                    || !variant.getMarketComplianceMap().isEmpty()
                    || variant.getChannelStatusMap().values().stream().anyMatch(status -> !"ACTIVE".equalsIgnoreCase(status))
                    || isFuture(variant.getEmbargoUntil(), now)
                    || isFuture(variant.getStreetDate(), now)) {
                return new PublishedSku("NOT_PUBLISHED", sku, null, null, null, null);
            }
            return new PublishedSku("PUBLISHED", sku, family.getId(), text(snapshot, "name"),
                    text(snapshot, "description"), family.getCategoryId());
        });
    }

    private static boolean isFuture(Instant instant, Instant now) {
        return instant != null && instant.isAfter(now);
    }

    private static String text(Map<String, Object> snapshot, String key) {
        return snapshot.get(key) instanceof String value && !value.isBlank() ? value : null;
    }

    public record PublishedSku(String status, String sku, UUID productId, String name,
                               String description, UUID categoryId) {}
}
