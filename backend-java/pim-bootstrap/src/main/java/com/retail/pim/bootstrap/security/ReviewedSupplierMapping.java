package com.retail.pim.bootstrap.security;

import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

/** Immutable rename rules supplied by trusted deployment configuration after steward review. */
public record ReviewedSupplierMapping(UUID supplierId, UUID categoryId, long schemaVersion,
                                      UUID mappingId, long version, String reviewer, String reviewReference,
                                      Map<String, String> fieldRenames) {
    public ReviewedSupplierMapping {
        if (supplierId == null || categoryId == null || mappingId == null || schemaVersion < 1 || version < 1
                || reviewer == null || reviewer.isBlank() || reviewReference == null || reviewReference.isBlank()) {
            throw new IllegalArgumentException("Mapping scope, version and review evidence are required");
        }
        fieldRenames = Map.copyOf(fieldRenames);
        if (fieldRenames.isEmpty() || fieldRenames.keySet().stream().anyMatch(String::isBlank)
                || fieldRenames.values().stream().anyMatch(String::isBlank)
                || new HashSet<>(fieldRenames.values()).size() != fieldRenames.size()) {
            throw new IllegalArgumentException("Mapping requires distinct nonblank destination fields");
        }
    }
}
