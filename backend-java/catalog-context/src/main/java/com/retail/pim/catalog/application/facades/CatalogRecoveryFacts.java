package com.retail.pim.catalog.application.facades;

import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import java.util.List;
import java.util.UUID;

/** Owner API for recording facts in the approved recovery projection stream. */
public interface CatalogRecoveryFacts {
    record Member(UUID skuId, String sku, long contentRevision) {}

    void release(Release release, List<Member> members);

    void restriction(UUID familyId, UUID skuId, String market, String channel, UUID holdId, long holdVersion, boolean cleared);

    void retired(UUID familyId, UUID skuId);
}
