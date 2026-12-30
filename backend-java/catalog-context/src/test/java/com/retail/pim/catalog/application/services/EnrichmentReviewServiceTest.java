package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.EnrichmentReviewRepository;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnrichmentReviewServiceTest {

    private InMemoryReviewRepo reviewRepo;
    private InMemoryProductRepo productRepo;
    private EnrichmentReviewService service;

    @BeforeEach
    void setUp() {
        reviewRepo = new InMemoryReviewRepo();
        productRepo = new InMemoryProductRepo();
        service = new EnrichmentReviewService(reviewRepo, productRepo);
    }

    @Test
    @DisplayName("submitForReview should queue low-confidence (< 0.85) payload as PENDING_REVIEW and apply on approval")
    void shouldQueueLowConfidenceAndApplyOnApproval() {
        ProductFamily family = ProductFamily.createDraft("PROD-AI-1", "AI Speaker", "Initial", UUID.randomUUID(), Map.of());
        productRepo.save(family);

        EnrichmentReviewItem queued = service.submitForReview(
                family.getId(),
                "SKU-AI-1",
                "Smart wireless speaker with spatial audio",
                Map.of("color", "Matte Black", "wattage", "30W"),
                0.72
        );

        assertEquals(EnrichmentReviewItem.ReviewStatus.PENDING_REVIEW, queued.getStatus());

        EnrichmentReviewItem approved = service.approveReviewItem(queued.getId(), "Verified by merchandiser");
        assertEquals(EnrichmentReviewItem.ReviewStatus.APPROVED, approved.getStatus());

        ProductFamily updated = productRepo.findById(family.getId()).orElseThrow();
        assertEquals("Matte Black", updated.getAttributes().get("color").asString());
        assertEquals("Smart wireless speaker with spatial audio", updated.getLocalizedDescriptions().get("en_US"));
    }

    @Test
    @DisplayName("rejectReviewItem should mark REJECTED without mutating ProductFamily")
    void shouldRejectWithoutMutatingProduct() {
        ProductFamily family = ProductFamily.createDraft("PROD-AI-2", "AI Lamp", "Initial", UUID.randomUUID(), Map.of());
        productRepo.save(family);

        EnrichmentReviewItem queued = service.submitForReview(
                family.getId(),
                "SKU-AI-2",
                "Hallucinated description",
                Map.of("material", "Gold"),
                0.45
        );

        EnrichmentReviewItem rejected = service.rejectReviewItem(queued.getId(), "Incorrect material");
        assertEquals(EnrichmentReviewItem.ReviewStatus.REJECTED, rejected.getStatus());
        assertFalse(productRepo.findById(family.getId()).orElseThrow().getAttributes().containsKey("material"));
    }

    @Test
    @DisplayName("submitForReview should auto-approve high-confidence (>= 0.85) payload into ProductFamily")
    void shouldAutoApproveHighConfidence() {
        ProductFamily family = ProductFamily.createDraft("PROD-AI-3", "AI Watch", "Initial", UUID.randomUUID(), Map.of());
        productRepo.save(family);

        EnrichmentReviewItem item = service.submitForReview(
                family.getId(),
                "SKU-AI-3",
                "High confidence copy",
                Map.of("water_resistant", "50m"),
                0.92
        );

        assertEquals(EnrichmentReviewItem.ReviewStatus.APPROVED, item.getStatus());
        assertTrue(productRepo.findById(family.getId()).orElseThrow().getAttributes().containsKey("water_resistant"));
    }

    private static class InMemoryReviewRepo implements EnrichmentReviewRepository {
        private final Map<UUID, EnrichmentReviewItem> store = new ConcurrentHashMap<>();

        @Override
        public EnrichmentReviewItem save(EnrichmentReviewItem item) {
            store.put(item.getId(), item);
            return item;
        }

        @Override
        public Optional<EnrichmentReviewItem> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public List<EnrichmentReviewItem> findByStatus(EnrichmentReviewItem.ReviewStatus status) {
            return store.values().stream().filter(i -> i.getStatus() == status).toList();
        }

        @Override
        public List<EnrichmentReviewItem> findByProductId(UUID productId) {
            return store.values().stream().filter(i -> i.getProductId().equals(productId)).toList();
        }
    }

    private static class InMemoryProductRepo implements ProductRepository {
        private final Map<UUID, ProductFamily> store = new ConcurrentHashMap<>();

        @Override
        public ProductFamily save(ProductFamily product) {
            store.put(product.getId(), product);
            return product;
        }

        @Override
        public Optional<ProductFamily> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public Optional<ProductFamily> findByCode(String code) {
            return store.values().stream().filter(p -> p.getCode().equalsIgnoreCase(code)).findFirst();
        }

        @Override
        public List<ProductFamily> findByStatus(ProductLifecycleState status, int page, int size) {
            return store.values().stream().filter(p -> p.getStatus() == status).toList();
        }

        @Override
        public List<ProductFamily> findAll(int page, int size) {
            return List.copyOf(store.values());
        }

        @Override
        public boolean existsByCode(String code) {
            return findByCode(code).isPresent();
        }

        @Override
        public Optional<ProductFamily> findByVariantId(UUID variantId) {
            return Optional.empty();
        }

        @Override
        public Optional<ProductFamily> findBySku(String sku) {
            return Optional.empty();
        }

        @Override
        public void deleteById(UUID id) {
            store.remove(id);
        }
    }
}
