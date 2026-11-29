package com.retail.pim.syndication.infrastructure.database;

import com.retail.pim.syndication.domain.model.ChannelItemProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adapter: Elasticsearch NoSQL Document Store for sub-10ms e-commerce read operations.
 * Uses RestClient when `pim.syndication.elasticsearch.enabled=true`, keeping the
 * ConcurrentHashMap store for standalone/test profiles.
 */
@Repository
public class ElasticsearchProjectionRepository {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchProjectionRepository.class);

    private final Map<String, ChannelItemProjection> searchIndex = new ConcurrentHashMap<>();
    private final boolean elasticsearchEnabled;
    private final String indexName;
    private final RestClient restClient;

    public ElasticsearchProjectionRepository() {
        this(false, "http://localhost:9200", "pim-channel-projections");
    }

    @Autowired
    public ElasticsearchProjectionRepository(
            @Value("${pim.syndication.elasticsearch.enabled:false}") boolean elasticsearchEnabled,
            @Value("${pim.syndication.elasticsearch.endpoint:http://localhost:9200}") String endpoint,
            @Value("${pim.syndication.elasticsearch.index:pim-channel-projections}") String indexName) {
        this.elasticsearchEnabled = elasticsearchEnabled;
        this.indexName = (indexName != null && !indexName.isBlank()) ? indexName.trim() : "pim-channel-projections";
        String cleanEndpoint = endpoint != null ? endpoint.trim().replaceAll("/+$", "") : "http://localhost:9200";
        this.restClient = elasticsearchEnabled ? RestClient.builder().baseUrl(cleanEndpoint).build() : null;
    }

    public void indexProductProjection(ChannelItemProjection projection) {
        String key = projection.getRegionCode() + ":" + projection.getSku();
        searchIndex.put(key, projection);
        if (elasticsearchEnabled && restClient != null) {
            try {
                restClient.put()
                        .uri("/{index}/_doc/{id}", indexName, key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(projection.toDetailProjection())
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception e) {
                log.warn("Elasticsearch: Failed to index [{}]: {}", key, e.getMessage());
            }
        }
        log.info("Elasticsearch: Indexed denormalized product document [{}] for region [{}] with readiness [{}]",
                projection.getSku(), projection.getRegionCode(), projection.getReadinessStatus());
    }

    public Optional<ChannelItemProjection> searchBySku(String regionCode, String sku) {
        String key = regionCode + ":" + sku;
        return Optional.ofNullable(searchIndex.get(key));
    }

    public Optional<ChannelItemProjection.SummaryProjection> searchSummaryBySku(String regionCode, String sku) {
        return searchBySku(regionCode, sku).map(ChannelItemProjection::toSummaryProjection);
    }

    public Optional<ChannelItemProjection.DetailProjection> searchDetailBySku(String regionCode, String sku) {
        return searchBySku(regionCode, sku).map(ChannelItemProjection::toDetailProjection);
    }

    public List<ChannelItemProjection.SummaryProjection> searchSummariesByRegion(String regionCode) {
        return searchIndex.values().stream()
                .filter(p -> p.getRegionCode().equalsIgnoreCase(regionCode))
                .map(ChannelItemProjection::toSummaryProjection)
                .toList();
    }

    public List<ChannelItemProjection> getAllProjections() {
        return new ArrayList<>(searchIndex.values());
    }

    public void deleteBySku(String regionCode, String sku) {
        String key = regionCode + ":" + sku;
        searchIndex.remove(key);
        if (elasticsearchEnabled && restClient != null) {
            try {
                restClient.delete()
                        .uri("/{index}/_doc/{id}", indexName, key)
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception e) {
                log.warn("Elasticsearch: Failed to delete [{}]: {}", key, e.getMessage());
            }
        }
        log.info("Elasticsearch: Deleted projection [{}] for region [{}]", sku, regionCode);
    }
}
