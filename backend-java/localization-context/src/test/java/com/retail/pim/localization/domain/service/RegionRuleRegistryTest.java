package com.retail.pim.localization.domain.service;

import com.retail.pim.localization.domain.model.RegionRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionRuleRegistryTest {

    @Test
    @DisplayName("Registry should bootstrap US, CA, MX and support dynamic region onboarding")
    void shouldSupportDynamicRegionOnboarding() {
        RegionRuleRegistry registry = new RegionRuleRegistry();
        assertTrue(registry.getOperationalRegionCodes().containsAll(Set.of("US", "CA", "MX")));

        RegionRule jpRule = new RegionRule("JP", "Japan", Set.of("ja_JP"), true, true);
        registry.registerRule(jpRule);

        assertTrue(registry.getRule("jp").isPresent());
        assertEquals("Japan", registry.getRule("JP").orElseThrow().regionName());
        assertEquals(4, registry.getAllOperationalRules().size());
    }
}
