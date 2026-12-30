package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.domain.repository.EnrichmentReviewRepository;
import com.retail.pim.catalog.infrastructure.persistence.entity.EnrichmentReviewItemJpaEntity;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresEnrichmentReviewRepository implements EnrichmentReviewRepository {

    private final SpringDataEnrichmentReviewRepository jpaRepository;
    private final ObjectMapper objectMapper;

    public PostgresEnrichmentReviewRepository(SpringDataEnrichmentReviewRepository jpaRepository,
                                              ObjectMapper objectMapper) {
        this.jpaRepository = jpaRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public EnrichmentReviewItem save(EnrichmentReviewItem item) {
        EnrichmentReviewItemJpaEntity saved = jpaRepository.save(toEntity(item));
        return toDomain(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EnrichmentReviewItem> findById(UUID id) {
        return jpaRepository.findById(id).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EnrichmentReviewItem> findByStatus(EnrichmentReviewItem.ReviewStatus status) {
        return jpaRepository.findByStatusOrderByCreatedAtAsc(status).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EnrichmentReviewItem> findByProductId(UUID productId) {
        return jpaRepository.findByProductIdOrderByCreatedAtDesc(productId).stream()
                .map(this::toDomain)
                .toList();
    }

    private EnrichmentReviewItemJpaEntity toEntity(EnrichmentReviewItem item) {
        EnrichmentReviewItemJpaEntity entity = new EnrichmentReviewItemJpaEntity();
        entity.setId(item.getId());
        entity.setProductId(item.getProductId());
        entity.setSku(item.getSku());
        entity.setProposedDescription(item.getProposedDescription());
        entity.setProposedAttributesJson(serializeMap(item.getProposedAttributes()));
        entity.setConfidenceScore(item.getConfidenceScore());
        entity.setStatus(item.getStatus());
        entity.setReviewerNotes(item.getReviewerNotes());
        entity.setCreatedAt(item.getCreatedAt());
        entity.setReviewedAt(item.getReviewedAt());
        return entity;
    }

    private EnrichmentReviewItem toDomain(EnrichmentReviewItemJpaEntity entity) {
        return new EnrichmentReviewItem(
                entity.getId(),
                entity.getProductId(),
                entity.getSku(),
                entity.getProposedDescription(),
                deserializeMap(entity.getProposedAttributesJson()),
                entity.getConfidenceScore(),
                entity.getStatus(),
                entity.getReviewerNotes(),
                entity.getCreatedAt(),
                entity.getReviewedAt()
        );
    }

    private String serializeMap(Map<String, String> map) {
        try {
            return objectMapper.writeValueAsString(map != null ? map : Map.of());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize proposed attributes", e);
        }
    }

    private Map<String, String> deserializeMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize proposed attributes", e);
        }
    }
}
