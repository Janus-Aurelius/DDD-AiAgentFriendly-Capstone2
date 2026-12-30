package com.retail.pim.catalog.application.facades;

import com.retail.pim.catalog.domain.valueobjects.AttributeValue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Working product facts for internal policy evaluation. */
public interface CatalogProductFacts {

    Optional<ProductFacts> findById(UUID productId);

    record ProductFacts(UUID categoryId, Long productVersion, Map<String, AttributeValue> attributes) {
        public ProductFacts {
            attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }
}
