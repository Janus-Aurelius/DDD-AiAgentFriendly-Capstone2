package com.retail.pim.catalog.infrastructure.persistence;

import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.infrastructure.persistence.entity.EnrichmentReviewItemJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataEnrichmentReviewRepository extends JpaRepository<EnrichmentReviewItemJpaEntity, UUID> {

    List<EnrichmentReviewItemJpaEntity> findByStatusOrderByCreatedAtAsc(EnrichmentReviewItem.ReviewStatus status);

    List<EnrichmentReviewItemJpaEntity> findByProductIdOrderByCreatedAtDesc(UUID productId);
}
