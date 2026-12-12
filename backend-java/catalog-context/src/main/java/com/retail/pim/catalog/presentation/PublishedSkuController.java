package com.retail.pim.catalog.presentation;

import com.retail.pim.catalog.application.services.PublishedSkuQuery;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "pim.agent.read-enabled", havingValue = "true")
public class PublishedSkuController {

    private final PublishedSkuQuery query;

    public PublishedSkuController(PublishedSkuQuery query) {
        this.query = query;
    }

    @GetMapping("/api/v1/catalog/published-skus")
    public ResponseEntity<PublishedSkuQuery.PublishedSku> getPublishedSku(@RequestParam String sku) {
        if (sku.isBlank() || sku.length() > 100) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.of(query.find(sku));
    }
}
