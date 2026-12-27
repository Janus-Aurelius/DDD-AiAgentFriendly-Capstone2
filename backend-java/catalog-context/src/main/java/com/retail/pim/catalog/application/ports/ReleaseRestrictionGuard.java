package com.retail.pim.catalog.application.ports;

import java.util.UUID;

/** Checks restrictions within the transaction that commits a Catalog release. */
public interface ReleaseRestrictionGuard {
    void requireReleasePermitted(UUID familyId, String market, String channel);

    default void requireReleaseWithFreshAssessment(UUID familyId, String market, String channel) {
        requireReleasePermitted(familyId, market, channel);
    }
}
