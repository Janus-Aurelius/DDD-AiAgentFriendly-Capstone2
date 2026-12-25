package com.retail.pim.catalog.presentation;

import com.retail.pim.catalog.application.services.PublishedSkuQuery;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantAvailabilityStatus;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublishedSkuControllerTest {

    private InMemoryProductRepo productRepo;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        productRepo = new InMemoryProductRepo();
        PublishedSkuQuery query = new PublishedSkuQuery(productRepo);
        PublishedSkuController controller = new PublishedSkuController(query);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("GET /api/v1/catalog/published-skus returns 200 PUBLISHED for trimmed/lowercase SKU")
    void returnsPublishedForNormalizedSku() throws Exception {
        UUID categoryId = UUID.randomUUID();
        ProductFamily family = ProductFamily.createDraft("DEMO-BOTTLES", "Thermos 750ml", "Stainless steel", categoryId, Map.of());
        family.addVariant(new Variant(
                UUID.randomUUID(),
                "DEMO-BTL-750",
                "Thermos 750ml",
                BigDecimal.TEN,
                "USD",
                new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm/kg"),
                Map.of(),
                List.of(DigitalAsset.primaryImage("https://example.com/img.png")),
                VariantAvailabilityStatus.AVAILABLE,
                true
        ));
        family.enrich(Map.of("en", "Stainless steel"), Map.of());
        family.approve();
        family.publish();
        productRepo.save(family);

        mockMvc.perform(get("/api/v1/catalog/published-skus").param("sku", "  demo-btl-750 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.sku").value("DEMO-BTL-750"))
                .andExpect(jsonPath("$.productId").value(family.getId().toString()))
                .andExpect(jsonPath("$.name").value("Thermos 750ml"))
                .andExpect(jsonPath("$.description").value("Stainless steel"))
                .andExpect(jsonPath("$.categoryId").value(categoryId.toString()));
    }

    @Test
    @DisplayName("GET /api/v1/catalog/published-skus returns 400 for blank or overlong SKU and 404 for unknown SKU")
    void returns400And404Appropriately() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/published-skus").param("sku", "   "))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/catalog/published-skus").param("sku", "A".repeat(101)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/catalog/published-skus").param("sku", "MISSING-SKU"))
                .andExpect(status().isNotFound());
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
            return Optional.empty();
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
