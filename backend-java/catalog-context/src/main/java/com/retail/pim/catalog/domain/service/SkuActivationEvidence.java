package com.retail.pim.catalog.domain.service;

import java.util.Optional;
import java.util.UUID;

/** Catalog's required evidence for activating a reviewed SKU at publication. */
public interface SkuActivationEvidence {

    Optional<Assessment> findFor(Target target);

    record Target(UUID familyId, UUID variantId, long familyWriteVersion, int familyRevision,
                  String locale, String channel) {}

    record Assessment(double complianceScore, boolean hasBlockingViolations, UUID verifiedPrimaryAssetId) {}
}
