package com.retail.pim.catalog.domain.repository;

import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EnrichmentReviewRepository {

    EnrichmentReviewItem save(EnrichmentReviewItem item);

    Optional<EnrichmentReviewItem> findById(UUID id);

    List<EnrichmentReviewItem> findByStatus(EnrichmentReviewItem.ReviewStatus status);

    List<EnrichmentReviewItem> findByProductId(UUID productId);
}
