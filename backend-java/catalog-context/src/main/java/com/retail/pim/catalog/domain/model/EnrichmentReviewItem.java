package com.retail.pim.catalog.domain.model;

import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.shared.domain.AggregateRoot;
import com.retail.pim.shared.exceptions.DomainException;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * HITL Enrichment Review Queue Aggregate Root.
 * Holds low-confidence (< 0.85) AI-generated enrichment payloads for human merchandiser approval.
 */
public class EnrichmentReviewItem extends AggregateRoot<UUID> {

    public enum ReviewStatus {
        PENDING_REVIEW,
        APPROVED,
        REJECTED
    }

    public static final double AUTO_APPROVE_THRESHOLD = 0.85;

    private final UUID productId;
    private final String sku;
    private final String proposedDescription;
    private final Map<String, String> proposedAttributes;
    private final double confidenceScore;
    private ReviewStatus status;
    private String reviewerNotes;
    private final Instant createdAt;
    private Instant reviewedAt;

    public EnrichmentReviewItem(UUID id, UUID productId, String sku, String proposedDescription,
                                Map<String, String> proposedAttributes, double confidenceScore,
                                ReviewStatus status, String reviewerNotes,
                                Instant createdAt, Instant reviewedAt) {
        super(id != null ? id : UUID.randomUUID());
        if (productId == null) {
            throw new DomainException("Product ID is required for enrichment review item");
        }
        if (confidenceScore < 0.0 || confidenceScore > 1.0) {
            throw new DomainException("Confidence score must be between 0.0 and 1.0");
        }
        this.productId = productId;
        this.sku = sku;
        this.proposedDescription = proposedDescription;
        this.proposedAttributes = proposedAttributes != null ? new HashMap<>(proposedAttributes) : new HashMap<>();
        this.confidenceScore = confidenceScore;
        this.status = status != null ? status : ReviewStatus.PENDING_REVIEW;
        this.reviewerNotes = reviewerNotes;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
        this.reviewedAt = reviewedAt;
    }

    public static EnrichmentReviewItem submit(UUID productId, String sku, String proposedDescription,
                                              Map<String, String> proposedAttributes, double confidenceScore) {
        ReviewStatus initialStatus = confidenceScore >= AUTO_APPROVE_THRESHOLD
                ? ReviewStatus.APPROVED
                : ReviewStatus.PENDING_REVIEW;
        Instant reviewed = initialStatus == ReviewStatus.APPROVED ? Instant.now() : null;
        String notes = initialStatus == ReviewStatus.APPROVED ? "Auto-approved (>= 0.85 confidence)" : null;
        return new EnrichmentReviewItem(
                UUID.randomUUID(),
                productId,
                sku,
                proposedDescription,
                proposedAttributes,
                confidenceScore,
                initialStatus,
                notes,
                Instant.now(),
                reviewed
        );
    }

    public void approve(String reviewerNotes) {
        if (this.status != ReviewStatus.PENDING_REVIEW) {
            throw new DomainException("Cannot approve review item in status: " + this.status);
        }
        this.status = ReviewStatus.APPROVED;
        this.reviewerNotes = reviewerNotes;
        this.reviewedAt = Instant.now();
    }

    public void reject(String reviewerNotes) {
        if (this.status != ReviewStatus.PENDING_REVIEW) {
            throw new DomainException("Cannot reject review item in status: " + this.status);
        }
        this.status = ReviewStatus.REJECTED;
        this.reviewerNotes = reviewerNotes;
        this.reviewedAt = Instant.now();
    }

    public UUID getProductId() { return productId; }
    public String getSku() { return sku; }
    public String getProposedDescription() { return proposedDescription; }
    public Map<String, String> getProposedAttributes() { return Collections.unmodifiableMap(proposedAttributes); }
    public double getConfidenceScore() { return confidenceScore; }
    public ReviewStatus getStatus() { return status; }
    public String getReviewerNotes() { return reviewerNotes; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReviewedAt() { return reviewedAt; }
}
