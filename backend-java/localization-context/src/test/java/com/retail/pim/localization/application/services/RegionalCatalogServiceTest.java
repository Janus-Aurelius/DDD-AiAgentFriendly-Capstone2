package com.retail.pim.localization.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.localization.application.commands.ApplyRegionalOverrideCommand;
import com.retail.pim.localization.domain.enums.RegionalStatus;
import com.retail.pim.localization.domain.model.RegionalCatalogItem;
import com.retail.pim.localization.domain.repository.RegionalCatalogRepository;
import com.retail.pim.localization.domain.service.RegionRuleRegistry;
import com.retail.pim.localization.domain.service.UomConverter;
import com.retail.pim.localization.domain.valueobjects.TranslationBlock;
import com.retail.pim.localization.infrastructure.persistence.LocalizationOutboxService;
import com.retail.pim.shared.domain.DomainEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionalCatalogServiceTest {

    private InMemoryRegionalRepo repository;
    private RecordingOutboxService outboxService;
    private RegionalCatalogService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRegionalRepo();
        outboxService = new RecordingOutboxService();
        service = new RegionalCatalogService(repository, outboxService, new UomConverter(), new RegionRuleRegistry());
    }

    @Test
    @DisplayName("fanOutRegionalItems should be non-destructive on re-publish and preserve overrides and translations")
    void shouldPreserveExistingOverridesAndTranslationsOnRepublish() {
        UUID productId = UUID.randomUUID();
        service.fanOutRegionalItems(productId, "SKU-500");

        assertEquals(3, countForProduct(productId));

        service.applyOverride(new ApplyRegionalOverrideCommand(productId, "CA", "weight", "10 lbs", "10 lbs", "Metric"));
        service.addTranslation(productId, "US", new TranslationBlock("en_US", "US Title", "US Desc", ""));

        // Re-publish fan-out
        service.fanOutRegionalItems(productId, "SKU-500");

        RegionalCatalogItem caItem = repository.findByGlobalProductAndRegion(productId, "CA").orElseThrow();
        assertEquals("4.54 kg", caItem.getOverrides().get("weight").getRegionalValue());

        RegionalCatalogItem usItem = repository.findByGlobalProductAndRegion(productId, "US").orElseThrow();
        assertEquals(RegionalStatus.READY_FOR_REGION, usItem.getStatus());
        assertTrue(usItem.getTranslations().containsKey("en_US"));
        assertEquals(1, outboxService.savedEvents.size());
    }

    private long countForProduct(UUID productId) {
        return repository.store.values().stream()
                .filter(i -> i.getGlobalProductId().equals(productId))
                .count();
    }

    private static class InMemoryRegionalRepo implements RegionalCatalogRepository {
        final Map<UUID, RegionalCatalogItem> store = new ConcurrentHashMap<>();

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

    private static class RecordingOutboxService extends LocalizationOutboxService {
        final List<DomainEvent> savedEvents = new ArrayList<>();

        RecordingOutboxService() {
            super(null, new ObjectMapper());
        }

        @Override
        public void saveEvent(String aggregateType, UUID aggregateId, DomainEvent event) {
            savedEvents.add(event);
        }
    }
}
