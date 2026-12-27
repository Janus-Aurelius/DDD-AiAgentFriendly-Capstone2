package com.retail.pim.compliance.application.facades;

import com.retail.pim.catalog.application.ports.ReleaseRestrictionGuard;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Lab-only veto. The release still needs Catalog and Compliance eligibility checks. */
@Component
@ConditionalOnProperty(name = "pim.recovery.scoped-holds", havingValue = "true")
public class ScopedReleaseRestrictionGuard implements ReleaseRestrictionGuard {
    private final ScopedHoldService holds;

    public ScopedReleaseRestrictionGuard(ScopedHoldService holds) {
        this.holds = holds;
    }

    @Override
    public void requireReleaseWithFreshAssessment(UUID familyId, String market, String channel) {
        holds.requireNoActiveRestriction(releaseScope(familyId, market, channel));
    }

    @Override
    public void requireReleasePermitted(UUID familyId, String market, String channel) {
        // The legacy command defaults denote unqualified scope.
        holds.requireReleasePermitted(releaseScope(familyId, market, channel));
    }

    private static Scope releaseScope(UUID familyId, String market, String channel) {
        return new Scope(familyId, null, null,
                "GLOBAL".equalsIgnoreCase(market) ? null : market,
                "ALL".equalsIgnoreCase(channel) ? null : channel);
    }
}
