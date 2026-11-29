package com.retail.pim.catalog.presentation;

import com.retail.pim.catalog.application.services.EnrichmentReviewService;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.EnrichmentReviewRepository;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EnrichmentReviewControllerTest {

    private InMemoryReviewRepo reviewRepo;
    private InMemoryProductRepo productRepo;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reviewRepo = new InMemoryReviewRepo();
        productRepo = new InMemoryProductRepo();
        EnrichmentReviewService service = new EnrichmentReviewService(reviewRepo, productRepo);
        EnrichmentReviewController controller = new EnrichmentReviewController(service, reviewRepo);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /api/v1/catalog/review-queue should queue item and allow listing and approval")
    void shouldSubmitListAndApproveReviewItem() throws Exception {
        ProductFamily family = ProductFamily.createDraft("PROD-Q-1", "Desk", "Initial", UUID.randomUUID(), Map.of());
        productRepo.save(family);

        mockMvc.perform(post("/api/v1/catalog/review-queue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + family.getId() + "\",\"sku\":\"SKU-Q-1\",\"proposedDescription\":\"Ergonomic desk\",\"proposedAttributes\":{\"finish\":\"Oak\"},\"confidenceScore\":0.70}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));

        mockMvc.perform(get("/api/v1/catalog/review-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        UUID reviewId = reviewRepo.findByStatus(EnrichmentReviewItem.ReviewStatus.PENDING_REVIEW).get(0).getId();

        mockMvc.perform(post("/api/v1/catalog/review-queue/{id}/approve", reviewId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerNotes\":\"Looks good\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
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
            return Optional.empty();
        }

        @Override
        public List<ProductFamily> findByStatus(ProductLifecycleState status, int page, int size) {
            return List.of();
        }

        @Override
        public List<ProductFamily> findAll(int page, int size) {
            return List.of();
        }

        @Override
        public boolean existsByCode(String code) {
            return false;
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
        }
    }
}
