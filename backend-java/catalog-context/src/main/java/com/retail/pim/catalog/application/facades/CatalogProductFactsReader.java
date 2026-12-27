package com.retail.pim.catalog.application.facades;

import com.retail.pim.catalog.domain.repository.ProductRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
class CatalogProductFactsReader implements CatalogProductFacts {

    private final ProductRepository products;

    CatalogProductFactsReader(ProductRepository products) {
        this.products = products;
    }

    @Override
    public Optional<ProductFacts> findById(UUID productId) {
        return products.findById(productId)
                .map(product -> new ProductFacts(product.getCategoryId(), product.getVersion(), product.getAttributes()));
    }
}
