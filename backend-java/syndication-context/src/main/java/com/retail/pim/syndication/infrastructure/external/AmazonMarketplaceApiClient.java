package com.retail.pim.syndication.infrastructure.external;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.syndication.application.ports.MarketplaceFeedClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * External Edge Adapter: Interacts with Amazon SP-API via configurable HTTP endpoint
 * with exponential backoff retries, falling back to structured logging in standalone mode.
 */
@Component
public class AmazonMarketplaceApiClient implements MarketplaceFeedClient {

    private static final Logger log = LoggerFactory.getLogger(AmazonMarketplaceApiClient.class);
    private static final int MAX_ATTEMPTS = 3;

    private final ObjectMapper objectMapper;
    private final String endpoint;
    private final RestClient restClient;

    public AmazonMarketplaceApiClient(ObjectMapper objectMapper) {
        this(objectMapper, "");
    }

    @Autowired
    public AmazonMarketplaceApiClient(
            ObjectMapper objectMapper,
            @Value("${pim.syndication.amazon.endpoint:}") String endpoint) {
        this.objectMapper = objectMapper;
        this.endpoint = endpoint != null ? endpoint.trim().replaceAll("/+$", "") : "";
        this.restClient = this.endpoint.isEmpty() ? null : RestClient.builder().baseUrl(this.endpoint).build();
    }

    @Override
    public boolean pushListingFeed(String sellerId, Map<String, Object> productPayload) {
        String json;
        try {
            json = objectMapper.writeValueAsString(productPayload);
        } catch (JsonProcessingException e) {
            log.error("Amazon SP-API: Failed to serialize syndication payload", e);
            return false;
        }

        if (restClient == null) {
            log.info("Amazon SP-API (standalone): Pushed product SKU [{}] to Amazon Seller [{}] feed:\n{}",
                    productPayload.get("sku"), sellerId, json);
            return true;
        }

        long backoffMs = 100L;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                restClient.post()
                        .uri("/feeds/2021-06-30/documents?sellerId={sellerId}", sellerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(json)
                        .retrieve()
                        .toBodilessEntity();
                log.info("Amazon SP-API: Dispatched SKU [{}] for seller [{}] on attempt {}",
                        productPayload.get("sku"), sellerId, attempt);
                return true;
            } catch (Exception e) {
                log.warn("Amazon SP-API: Attempt {}/{} failed for SKU [{}]: {}",
                        attempt, MAX_ATTEMPTS, productPayload.get("sku"), e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                    backoffMs *= 2;
                }
            }
        }
        return false;
    }
}
