package com.retail.pim.syndication;

import com.retail.pim.syndication.application.facades.SyndicationModuleFacade;
import com.retail.pim.syndication.application.facades.SyndicationModuleFacadeImpl;
import com.retail.pim.syndication.infrastructure.redis.RedisBlacklistRepository;
import com.retail.pim.syndication.presentation.controllers.StorefrontAvailabilityController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Legacy storefront Redis mask adapter tests")
class BundleRedisMaskingTest {

    private RedisBlacklistRepository blacklistRepository;
    private SyndicationModuleFacade syndicationFacade;
    private StorefrontAvailabilityController availabilityController;

    private final String componentSku = "SKU-CBL";
    private final Set<String> redisBlacklistSet = new HashSet<>();

    @BeforeEach
    void setUp() {
        redisBlacklistSet.clear();

        // In-memory Redis simulation for exact behavioral verification
        blacklistRepository = mock(RedisBlacklistRepository.class);

        doAnswer(inv -> {
            redisBlacklistSet.add(inv.getArgument(0));
            return null;
        }).when(blacklistRepository).blacklistComponent(anyString());

        when(blacklistRepository.isComponentBlacklisted(anyString()))
                .thenAnswer(inv -> redisBlacklistSet.contains(inv.getArgument(0)));

        when(blacklistRepository.areComponentsBlacklisted(anyList()))
                .thenAnswer(inv -> {
                    List<String> skus = inv.getArgument(0);
                    return skus.stream().map(redisBlacklistSet::contains).toList();
                });

        syndicationFacade = new SyndicationModuleFacadeImpl(blacklistRepository);
        availabilityController = new StorefrontAvailabilityController(syndicationFacade);

    }

    @Test
    @DisplayName("Legacy Redis mask adapter denies when a component is blacklisted")
    void shouldMaskBlacklistedComponent() {
        // Before suspension: Bundle is AVAILABLE
        List<String> bundleComponents = List.of("SKU-CONSOLE", componentSku);
        ResponseEntity<StorefrontAvailabilityController.BundleAvailabilityResponse> beforeResponse =
                availabilityController.getBundleAvailability("BUNDLE-GAMING-01", bundleComponents);

        assertTrue(beforeResponse.getBody().available(), "Bundle must initially be available");

        syndicationFacade.notifyComponentBlacklisted(componentSku);
        assertTrue(redisBlacklistSet.contains(componentSku));

        ResponseEntity<StorefrontAvailabilityController.BundleAvailabilityResponse> afterResponse =
                availabilityController.getBundleAvailability("BUNDLE-GAMING-01", bundleComponents);

        assertFalse(afterResponse.getBody().available(),
                "Blacklisted components deny availability");
        assertEquals(List.of(componentSku), afterResponse.getBody().blacklistedComponents());
    }
}
