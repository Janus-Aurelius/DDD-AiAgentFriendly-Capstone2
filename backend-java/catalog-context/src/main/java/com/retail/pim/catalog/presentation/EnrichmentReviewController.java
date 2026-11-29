package com.retail.pim.catalog.presentation;

import com.retail.pim.catalog.application.services.EnrichmentReviewService;
import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.domain.repository.EnrichmentReviewRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HITL Review Queue Controller for AI-generated low-confidence (< 0.85) enrichments.
 */
@RestController
@RequestMapping("/api/v1/catalog/review-queue")
public class EnrichmentReviewController {

    private final EnrichmentReviewService reviewService;
    private final EnrichmentReviewRepository reviewRepository;

    public EnrichmentReviewController(EnrichmentReviewService reviewService,
                                      EnrichmentReviewRepository reviewRepository) {
        this.reviewService = reviewService;
        this.reviewRepository = reviewRepository;
    }

    public record SubmitReviewRequest(
            UUID productId,
            String sku,
            String proposedDescription,
            Map<String, String> proposedAttributes,
            double confidenceScore
    ) {}

    public record ReviewDecisionRequest(String reviewerNotes) {}

    public record ReviewItemResponse(
            UUID id,
            UUID productId,
            String sku,
            String proposedDescription,
            Map<String, String> proposedAttributes,
            double confidenceScore,
            EnrichmentReviewItem.ReviewStatus status,
            String reviewerNotes,
            Instant createdAt,
            Instant reviewedAt
    ) {
        public static ReviewItemResponse fromDomain(EnrichmentReviewItem item) {
            return new ReviewItemResponse(
                    item.getId(),
                    item.getProductId(),
                    item.getSku(),
                    item.getProposedDescription(),
                    item.getProposedAttributes(),
                    item.getConfidenceScore(),
                    item.getStatus(),
                    item.getReviewerNotes(),
                    item.getCreatedAt(),
                    item.getReviewedAt()
            );
        }
    }

    @PostMapping
    public ResponseEntity<ReviewItemResponse> submitForReview(@RequestBody SubmitReviewRequest request) {
        EnrichmentReviewItem saved = reviewService.submitForReview(
                request.productId(),
                request.sku(),
                request.proposedDescription(),
                request.proposedAttributes(),
                request.confidenceScore()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(ReviewItemResponse.fromDomain(saved));
    }

    @GetMapping
    public ResponseEntity<List<ReviewItemResponse>> listByStatus(
            @RequestParam(defaultValue = "PENDING_REVIEW") EnrichmentReviewItem.ReviewStatus status) {
        List<ReviewItemResponse> items = reviewRepository.findByStatus(status).stream()
                .map(ReviewItemResponse::fromDomain)
                .toList();
        return ResponseEntity.ok(items);
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<ReviewItemResponse> approve(
            @PathVariable UUID id,
            @RequestBody(required = false) ReviewDecisionRequest request) {
        String notes = request != null ? request.reviewerNotes() : null;
        EnrichmentReviewItem approved = reviewService.approveReviewItem(id, notes);
        return ResponseEntity.ok(ReviewItemResponse.fromDomain(approved));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ReviewItemResponse> reject(
            @PathVariable UUID id,
            @RequestBody(required = false) ReviewDecisionRequest request) {
        String notes = request != null ? request.reviewerNotes() : null;
        EnrichmentReviewItem rejected = reviewService.rejectReviewItem(id, notes);
        return ResponseEntity.ok(ReviewItemResponse.fromDomain(rejected));
    }
}
