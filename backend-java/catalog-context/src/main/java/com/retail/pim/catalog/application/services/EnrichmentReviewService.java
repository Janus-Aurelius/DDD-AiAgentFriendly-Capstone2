package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.model.EnrichmentReviewItem;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.EnrichmentReviewRepository;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.shared.exceptions.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
public class EnrichmentReviewService {

    private final EnrichmentReviewRepository reviewRepository;
    private final ProductRepository productRepository;

    public EnrichmentReviewService(EnrichmentReviewRepository reviewRepository,
                                   ProductRepository productRepository) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
    }

    public EnrichmentReviewItem submitForReview(UUID productId, String sku, String proposedDescription,
                                                Map<String, String> proposedAttributes, double confidenceScore) {
        ProductFamily product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", productId));

        EnrichmentReviewItem item = EnrichmentReviewItem.submit(
                productId, sku, proposedDescription, proposedAttributes, confidenceScore);
        EnrichmentReviewItem saved = reviewRepository.save(item);

        if (saved.getStatus() == EnrichmentReviewItem.ReviewStatus.APPROVED) {
            applyToProduct(product, saved);
            productRepository.save(product);
        }
        return saved;
    }

    public EnrichmentReviewItem approveReviewItem(UUID reviewId, String reviewerNotes) {
        EnrichmentReviewItem item = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("EnrichmentReviewItem", reviewId));
        ProductFamily product = productRepository.findById(item.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException("ProductFamily", item.getProductId()));

        item.approve(reviewerNotes);
        applyToProduct(product, item);
        productRepository.save(product);
        return reviewRepository.save(item);
    }

    public EnrichmentReviewItem rejectReviewItem(UUID reviewId, String reviewerNotes) {
        EnrichmentReviewItem item = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("EnrichmentReviewItem", reviewId));
        item.reject(reviewerNotes);
        return reviewRepository.save(item);
    }

    private void applyToProduct(ProductFamily product, EnrichmentReviewItem item) {
        Map<String, String> localized = new HashMap<>();
        if (item.getProposedDescription() != null && !item.getProposedDescription().isBlank()) {
            localized.put("en_US", item.getProposedDescription());
        }
        Map<String, AttributeValue> attrs = new HashMap<>();
        item.getProposedAttributes().forEach((k, v) -> attrs.put(k, AttributeValue.ofString(v)));

        if (!localized.isEmpty()) {
            product.enrich(localized, attrs);
        } else {
            attrs.forEach(product::setAttribute);
        }
    }
}
