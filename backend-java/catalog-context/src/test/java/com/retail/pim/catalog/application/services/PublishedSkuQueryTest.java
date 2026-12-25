package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.RestrictionReason;
import com.retail.pim.catalog.domain.enums.VariantAvailabilityStatus;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

class PublishedSkuQueryTest {

    private InMemoryProductRepo productRepo;
    private PublishedSkuQuery query;

    @BeforeEach
    void setUp() {
        productRepo = new InMemoryProductRepo();
        query = new PublishedSkuQuery(productRepo);
    }

    @Test
    @DisplayName("Returns PUBLISHED with snapshot name/description and normalized SKU")
    void returnsPublishedSkuWithNormalizedInput() {
        UUID categoryId = UUID.randomUUID();
        ProductFamily family = createPublishedFamily("DEMO-BTL-750", categoryId, "Bottle 750ml", "Steel bottle");
        productRepo.save(family);

        Optional<PublishedSkuQuery.PublishedSku> result = query.find("  demo-btl-750 ");

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("PUBLISHED");
        assertThat(result.get().sku()).isEqualTo("DEMO-BTL-750");
        assertThat(result.get().productId()).isEqualTo(family.getId());
        assertThat(result.get().name()).isEqualTo("Bottle 750ml");
        assertThat(result.get().description()).isEqualTo("Steel bottle");
        assertThat(result.get().categoryId()).isEqualTo(categoryId);
    }

    @Test
    @DisplayName("Returns empty for null, blank, or unknown SKU")
    void returnsEmptyForMissingOrBlankSku() {
        assertThat(query.find(null)).isEmpty();
        assertThat(query.find("   ")).isEmpty();
        assertThat(query.find("UNKNOWN-SKU")).isEmpty();
    }

    @Test
    @DisplayName("Returns NOT_PUBLISHED when variant is SKU_DRAFT even if present in snapshot")
    void rejectsDraftVariantInSnapshot() {
        ProductFamily family = restoreFamily(
                "DRAFT-IN-SNAP",
                FamilyLifecycleState.FAMILY_PUBLISHED,
                Set.of(),
                Map.of("name", "Bottle", "publishedSkus", List.of("DRAFT-IN-SNAP")),
                true,
                VariantAvailabilityStatus.AVAILABLE,
                VariantLifecycleState.SKU_DRAFT,
                Set.of(),
                Set.of(),
                Map.of(),
                Map.of(),
                null,
                null
        );
        productRepo.save(family);

        var result = query.find("DRAFT-IN-SNAP").orElseThrow();
        assertNotPublished(result, "DRAFT-IN-SNAP");
    }

    @Test
    @DisplayName("Returns NOT_PUBLISHED when variant is SKU_INCOMPLETE or DISCONTINUED")
    void rejectsIncompleteOrDiscontinuedVariant() {
        ProductFamily incomplete = restoreFamily(
                "INC-SKU",
                FamilyLifecycleState.FAMILY_PUBLISHED,
                Set.of(),
                Map.of("name", "Bottle", "publishedSkus", List.of("INC-SKU")),
                true,
                VariantAvailabilityStatus.SKU_INCOMPLETE,
                VariantLifecycleState.SKU_ACTIVE,
                Set.of(),
                Set.of(),
                Map.of(),
                Map.of(),
                null,
                null
        );
        productRepo.save(incomplete);

        assertNotPublished(query.find("INC-SKU").orElseThrow(), "INC-SKU");
    }

    @Test
    @DisplayName("Allows positive market compliance labels (COMPLIANT/ACTIVE) and blocks restricted ones")
    void distinguishesCompliantFromRestrictedMarketLabels() {
        ProductFamily compliant = restoreFamily(
                "COMP-SKU",
                FamilyLifecycleState.FAMILY_PUBLISHED,
                Set.of(),
                Map.of("name", "Bottle", "publishedSkus", List.of("COMP-SKU")),
                true,
                VariantAvailabilityStatus.AVAILABLE,
                VariantLifecycleState.SKU_ACTIVE,
                Set.of(),
                Set.of(),
                Map.of("US", "COMPLIANT", "EU", "ACTIVE"),
                Map.of("WEB", "ACTIVE"),
                null,
                null
        );
        ProductFamily restricted = restoreFamily(
                "MASKED-SKU",
                FamilyLifecycleState.FAMILY_PUBLISHED,
                Set.of(),
                Map.of("name", "Bottle", "publishedSkus", List.of("MASKED-SKU")),
                true,
                VariantAvailabilityStatus.AVAILABLE,
                VariantLifecycleState.SKU_ACTIVE,
                Set.of(),
                Set.of(),
                Map.of("US", "COMPLIANT", "CA", RestrictionReason.RESTRICTED.name()),
                Map.of("WEB", "ACTIVE"),
                null,
                null
        );
        productRepo.save(compliant);
        productRepo.save(restricted);

        assertThat(query.find("COMP-SKU").orElseThrow().status()).isEqualTo("PUBLISHED");
        assertNotPublished(query.find("MASKED-SKU").orElseThrow(), "MASKED-SKU");
    }

    @Test
    @DisplayName("Returns NOT_PUBLISHED when family hold, channel non-ACTIVE, embargo, or streetDate is active")
    void rejectsHeldChannelHiddenOrFutureDatedVariant() {
        Instant future = Instant.now().plus(2, ChronoUnit.DAYS);
        productRepo.save(restoreFamily("HELD-SKU", FamilyLifecycleState.FAMILY_PUBLISHED, Set.of("LEGAL_HOLD"),
                Map.of("name", "Held", "publishedSkus", List.of("HELD-SKU")),
                true, VariantAvailabilityStatus.AVAILABLE, VariantLifecycleState.SKU_ACTIVE,
                Set.of(), Set.of(), Map.of(), Map.of(), null, null));
        productRepo.save(restoreFamily("HIDDEN-CH", FamilyLifecycleState.FAMILY_PUBLISHED, Set.of(),
                Map.of("name", "Hidden", "publishedSkus", List.of("HIDDEN-CH")),
                true, VariantAvailabilityStatus.AVAILABLE, VariantLifecycleState.SKU_ACTIVE,
                Set.of(), Set.of(), Map.of(), Map.of("WEB", "HIDDEN"), null, null));
        productRepo.save(restoreFamily("EMBARGO-SKU", FamilyLifecycleState.FAMILY_PUBLISHED, Set.of(),
                Map.of("name", "Embargo", "publishedSkus", List.of("EMBARGO-SKU")),
                true, VariantAvailabilityStatus.AVAILABLE, VariantLifecycleState.SKU_ACTIVE,
                Set.of(), Set.of(), Map.of(), Map.of(), future, null));

        assertNotPublished(query.find("HELD-SKU").orElseThrow(), "HELD-SKU");
        assertNotPublished(query.find("HIDDEN-CH").orElseThrow(), "HIDDEN-CH");
        assertNotPublished(query.find("EMBARGO-SKU").orElseThrow(), "EMBARGO-SKU");
    }

    private static void assertNotPublished(PublishedSkuQuery.PublishedSku dto, String expectedSku) {
        assertThat(dto.status()).isEqualTo("NOT_PUBLISHED");
        assertThat(dto.sku()).isEqualTo(expectedSku);
        assertThat(dto.productId()).isNull();
        assertThat(dto.name()).isNull();
        assertThat(dto.description()).isNull();
        assertThat(dto.categoryId()).isNull();
    }

    private static ProductFamily createPublishedFamily(String sku, UUID categoryId, String name, String description) {
        ProductFamily family = ProductFamily.createDraft("CODE-" + sku, name, description, categoryId, Map.of());
        Variant variant = new Variant(
                UUID.randomUUID(),
                sku,
                name,
                BigDecimal.TEN,
                "USD",
                new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm/kg"),
                Map.of(),
                List.of(DigitalAsset.primaryImage("https://example.com/img.png")),
                VariantAvailabilityStatus.AVAILABLE,
                true
        );
        family.addVariant(variant);
        family.enrich(Map.of("en", description), Map.of());
        family.approve();
        family.publish();
        return family;
    }

    private static ProductFamily restoreFamily(
            String sku,
            FamilyLifecycleState familyState,
            Set<String> familyHolds,
            Map<String, Object> snapshot,
            boolean active,
            VariantAvailabilityStatus availability,
            VariantLifecycleState variantState,
            Set<String> variantHolds,
            Set<String> suspendedComponents,
            Map<String, String> marketComplianceMap,
            Map<String, String> channelStatusMap,
            Instant embargoUntil,
            Instant streetDate
    ) {
        Instant now = Instant.now();
        Variant variant = Variant.restore(new Variant.StoredState(
                UUID.randomUUID(), sku, sku, BigDecimal.TEN, "USD",
                new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm/kg"),
                Map.of(), List.of(DigitalAsset.primaryImage("https://example.com/img.png")),
                availability, active, variantState, variantHolds, channelStatusMap, marketComplianceMap,
                suspendedComponents, embargoUntil, streetDate, false, 0, 1L, null, null, now, now
        ));
        return ProductFamily.restore(
                UUID.randomUUID(),
                "CODE-" + sku,
                "Family " + sku,
                "Draft desc",
                Map.of(),
                UUID.randomUUID(),
                ProductLifecycleState.PUBLISHED,
                Map.of(),
                snapshot,
                1,
                0L,
                familyHolds,
                familyState,
                List.of(variant),
                now,
                now
        );
    }

    private static class InMemoryProductRepo implements ProductRepository {
        private final Map<UUID, ProductFamily> store = new ConcurrentHashMap<>();

        @Override
        public ProductFamily save(ProductFamily productFamily) {
            store.put(productFamily.getId(), productFamily);
            return productFamily;
        }

        @Override
        public Optional<ProductFamily> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public Optional<ProductFamily> findByCode(String code) {
            return store.values().stream().filter(f -> f.getCode().equalsIgnoreCase(code)).findFirst();
        }

        @Override
        public Optional<ProductFamily> findBySku(String sku) {
            return store.values().stream().filter(f -> f.getVariantBySku(sku) != null).findFirst();
        }

        @Override
        public Optional<ProductFamily> findByVariantId(UUID variantId) {
            return Optional.empty();
        }

        @Override
        public List<ProductFamily> findByStatus(ProductLifecycleState status, int page, int size) {
            return List.of();
        }

        @Override
        public List<ProductFamily> findAll(int page, int size) {
            return List.copyOf(store.values());
        }

        @Override
        public void deleteById(UUID id) {
            store.remove(id);
        }

        @Override
        public boolean existsByCode(String code) {
            return false;
        }
    }
}
