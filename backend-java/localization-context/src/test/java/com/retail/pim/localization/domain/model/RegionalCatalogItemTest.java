package com.retail.pim.localization.domain.model;

import com.retail.pim.localization.domain.enums.RegionalStatus;
import com.retail.pim.localization.domain.events.RegionalItemPublished;
import com.retail.pim.localization.domain.valueobjects.TranslationBlock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionalCatalogItemTest {

    @Test
    @DisplayName("CA region requires fr_CA translation with safety warnings before becoming READY_FOR_REGION")
    void shouldRequireFrenchSafetyWarningsForCanada() {
        RegionalCatalogItem item = new RegionalCatalogItem(UUID.randomUUID(), UUID.randomUUID(), "SKU-1", "CA");
        item.addTranslationBlock(new TranslationBlock("fr_CA", "Titre", "Desc", ""));
        assertFalse(item.evaluateReadiness(RegionRule.canadaDefault()));
        assertEquals(RegionalStatus.PENDING_TRANSLATION, item.getStatus());

        item.addTranslationBlock(new TranslationBlock("en_CA", "Title", "Desc", ""));
        item.addTranslationBlock(new TranslationBlock("fr_CA", "Titre", "Desc", "Avertissement de sécurité"));
        assertTrue(item.evaluateReadiness(RegionRule.canadaDefault()));
        assertEquals(RegionalStatus.READY_FOR_REGION, item.getStatus());
        assertEquals(1, item.getDomainEvents().size());
        assertInstanceOf(RegionalItemPublished.class, item.getDomainEvents().get(0));
    }

    @Test
    @DisplayName("evaluateReadiness should evaluate against dynamic RegionRule")
    void shouldEvaluateDynamicRegionRule() {
        RegionRule euRule = new RegionRule("EU", "European Union", Set.of("de_DE", "fr_FR"), false, true);
        RegionalCatalogItem item = new RegionalCatalogItem(UUID.randomUUID(), UUID.randomUUID(), "SKU-2", "EU");
        item.addTranslationBlock(new TranslationBlock("de_DE", "Titel", "Beschreibung", ""));
        assertFalse(item.evaluateReadiness(euRule));

        item.addTranslationBlock(new TranslationBlock("fr_FR", "Titre", "Description", ""));
        assertTrue(item.evaluateReadiness(euRule));
        assertEquals(RegionalStatus.READY_FOR_REGION, item.getStatus());
    }
}
