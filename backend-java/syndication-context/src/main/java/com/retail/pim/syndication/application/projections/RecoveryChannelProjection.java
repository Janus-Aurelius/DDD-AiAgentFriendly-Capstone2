package com.retail.pim.syndication.application.projections;

import java.util.UUID;

/** Internal stream-derived view for the approved Vietnam online channel. */
public interface RecoveryChannelProjection {
    enum State { UNKNOWN, RECOVERY_REQUIRED, RETIRED, WITHHELD, RECHECK_REQUIRED, NOT_RELEASED, RELEASED }

    record ReleaseMember(UUID releaseId, long releaseVersion, long releaseSequence, String sku, long contentRevision) {}

    record View(long cursor, State state, ReleaseMember member) {}

    View find(UUID familyId, UUID skuId);
}
