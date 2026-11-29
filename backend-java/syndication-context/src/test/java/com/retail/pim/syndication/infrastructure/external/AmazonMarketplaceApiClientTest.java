package com.retail.pim.syndication.infrastructure.external;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.syndication.application.ports.MarketplaceFeedClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmazonMarketplaceApiClientTest {

    @Test
    @DisplayName("AmazonMarketplaceApiClient should implement MarketplaceFeedClient and push feed in standalone mode")
    void shouldImplementPortAndPushFeed() {
        AmazonMarketplaceApiClient client = new AmazonMarketplaceApiClient(new ObjectMapper());
        assertInstanceOf(MarketplaceFeedClient.class, client);

        boolean result = client.pushListingFeed("SELLER-123", Map.of("sku", "SKU-99", "title", "Speaker"));
        assertTrue(result);
    }
}
