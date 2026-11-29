package com.retail.pim.catalog.infrastructure.persistence.entity;

import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity mapping table `catalog.enrichment_review_queue`.
 */
@Entity
@Table(name = "enrichment_review_queue", schema = "catalog")
public class EnrichmentReviewItemJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "sku", length = 100)
    private String sku;

    @Column(name = "proposed_description", columnDefinition = "TEXT")
    private String proposedDescription;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposed_attributes", nullable = false, columnDefinition = "jsonb")
    private String proposedAttributesJson = "{}";

    @Column(name = "confidence_score", nullable = false)
    private double confidenceScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private EnrichmentReviewItem.ReviewStatus status = EnrichmentReviewItem.ReviewStatus.PENDING_REVIEW;

    @Column(name = "reviewer_notes", columnDefinition = "TEXT")
    private String reviewerNotes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    public EnrichmentReviewItemJpaEntity() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getProductId() { return productId; }
    public void setProductId(UUID productId) { this.productId = productId; }

    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }

    public String getProposedDescription() { return proposedDescription; }
    public void setProposedDescription(String proposedDescription) { this.proposedDescription = proposedDescription; }

    public String getProposedAttributesJson() { return proposedAttributesJson; }
    public void setProposedAttributesJson(String proposedAttributesJson) { this.proposedAttributesJson = proposedAttributesJson; }

    public double getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(double confidenceScore) { this.confidenceScore = confidenceScore; }

    public EnrichmentReviewItem.ReviewStatus getStatus() { return status; }
    public void setStatus(EnrichmentReviewItem.ReviewStatus status) { this.status = status; }

    public String getReviewerNotes() { return reviewerNotes; }
    public void setReviewerNotes(String reviewerNotes) { this.reviewerNotes = reviewerNotes; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
}
