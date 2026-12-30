package com.retail.pim.catalog.application.facades;

import java.util.Optional;
import java.util.UUID;

/** Catalog identity and legacy restrictions for a hold target. */
public interface CatalogHoldTargetFacts {
    boolean lockFamily(UUID familyId);

    Optional<Target> find(UUID familyId, UUID skuId);

    record Target(boolean legacyWithheld) {}
}
