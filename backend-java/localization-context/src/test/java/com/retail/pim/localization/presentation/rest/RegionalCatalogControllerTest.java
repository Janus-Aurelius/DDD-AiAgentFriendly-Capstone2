package com.retail.pim.localization.presentation.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.localization.application.services.RegionalCatalogService;
import com.retail.pim.localization.domain.enums.RegionalStatus;
import com.retail.pim.localization.domain.model.RegionalCatalogItem;
import com.retail.pim.localization.domain.repository.RegionalCatalogRepository;
import com.retail.pim.localization.domain.service.RegionRuleRegistry;
import com.retail.pim.localization.domain.service.UomConverter;
import com.retail.pim.localization.infrastructure.persistence.LocalizationOutboxService;
import com.retail.pim.shared.domain.DomainEvent;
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

class RegionalCatalogControllerTest {

    private InMemoryRepo repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRepo();
        RegionRuleRegistry ruleRegistry = new RegionRuleRegistry();
        LocalizationOutboxService outbox = new LocalizationOutboxService(null, new ObjectMapper()) {
            @Override
            public void saveEvent(String aggregateType, UUID aggregateId, DomainEvent event) {
                // no-op
            }
        };
        RegionalCatalogService service = new RegionalCatalogService(repository, outbox, new UomConverter(), ruleRegistry);
        RegionalCatalogController controller = new RegionalCatalogController(service, repository, ruleRegistry);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST overrides and translations should convert UoM and transition regional item to READY_FOR_REGION")
    void shouldApplyOverridesAndTranslationsViaRest() throws Exception {
        UUID productId = UUID.randomUUID();
        repository.save(new RegionalCatalogItem(UUID.randomUUID(), productId, "SKU-10", "MX"));

        mockMvc.perform(post("/api/v1/localization/items/{productId}/regions/MX/overrides", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attributeKey\":\"weight\",\"globalDefaultValue\":\"10 lbs\",\"regionalValue\":\"10 lbs\",\"reason\":\"Metric\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overrides.weight").value("4.54 kg"));

        mockMvc.perform(post("/api/v1/localization/items/{productId}/regions/MX/translations", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locale\":\"es_MX\",\"localizedTitle\":\"Producto\",\"localizedDescription\":\"Desc\",\"safetyWarnings\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_REGION"));

        mockMvc.perform(get("/api/v1/localization/items/{productId}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].regionCode").value("MX"));
    }

    @Test
    @DisplayName("POST and GET /api/v1/localization/items/rules should register and list RegionRules")
    void shouldRegisterAndListRegionRules() throws Exception {
        mockMvc.perform(post("/api/v1/localization/items/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"regionCode\":\"EU\",\"regionName\":\"Europe\",\"requiredLocales\":[\"de_DE\"],\"requiresSafetyWarnings\":false,\"requiresMetricUom\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.regionCode").value("EU"));

        mockMvc.perform(get("/api/v1/localization/items/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
    }

    private static class InMemoryRepo implements RegionalCatalogRepository {
        private final Map<UUID, RegionalCatalogItem> store = new ConcurrentHashMap<>();

        @Override
        public RegionalCatalogItem save(RegionalCatalogItem item) {
            store.put(item.getId(), item);
            return item;
        }

        @Override
        public Optional<RegionalCatalogItem> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public Optional<RegionalCatalogItem> findByGlobalProductAndRegion(UUID globalProductId, String regionCode) {
            return store.values().stream()
                    .filter(i -> i.getGlobalProductId().equals(globalProductId) && i.getRegionCode().equalsIgnoreCase(regionCode))
                    .findFirst();
        }

        @Override
        public List<RegionalCatalogItem> findByRegion(String regionCode) {
            return store.values().stream()
                    .filter(i -> i.getRegionCode().equalsIgnoreCase(regionCode))
                    .toList();
        }

        @Override
        public void deleteById(UUID id) {
            store.remove(id);
        }
    }
}
