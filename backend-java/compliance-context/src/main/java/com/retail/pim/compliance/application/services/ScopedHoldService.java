package com.retail.pim.compliance.application.services;

import com.retail.pim.catalog.application.facades.CatalogHoldTargetFacts;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository;
import com.retail.pim.shared.exceptions.DomainException;
import java.util.List;
import java.util.Objects;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository.HoldVersion;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScopedHoldService {
    public enum Restriction { WITHHELD, RECHECK_REQUIRED }

    private final ScopedHoldRepository holds;
    private final CatalogHoldTargetFacts catalog;
    private final CatalogRecoveryFacts facts;

    public ScopedHoldService(ScopedHoldRepository holds, CatalogHoldTargetFacts catalog, CatalogRecoveryFacts facts) {
        this.holds = holds;
        this.catalog = catalog;
        this.facts = facts;
    }

    @Transactional
    public ScopedHold place(UUID holdId, Scope scope, String reason, UUID evidence, Actor actor) {
        Objects.requireNonNull(holdId, "Hold ID is required");
        Objects.requireNonNull(evidence, "Placement evidence is required");
        Objects.requireNonNull(actor, "Authenticated actor is required");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Hold reason is required");
        }
        lockTarget(scope);

        String code = reason.trim();
        boolean inserted = holds.insertIfAbsent(holdId, scope, code, evidence, actor);
        ScopedHold stored = holds.lock(holdId).orElseThrow();
        if (!stored.scope().equals(scope) || !stored.reason().equals(code)
                || !stored.evidenceId().equals(evidence) || !stored.placedBy().equals(actor)) {
            throw new DomainException("Hold ID belongs to a different placement");
        }
        if (inserted) {
            recordRestriction(stored, false);
        }
        return stored;
    }

    @Transactional
    public ScopedHold clear(UUID holdId, Scope scope, long expectedVersion, UUID evidence, Actor actor) {
        Objects.requireNonNull(holdId, "Hold ID is required");
        Objects.requireNonNull(evidence, "Clearance evidence is required");
        Objects.requireNonNull(actor, "Authenticated actor is required");
        lockTarget(scope);
        var hold = holds.lock(holdId)
                .filter(stored -> stored.scope().equals(scope))
                .orElseThrow(() -> new DomainException("Hold is unavailable for this scope"));

        if (hold.clearance() != null && expectedVersion == hold.version() - 1
                && hold.clearance().actor().equals(actor) && hold.clearance().evidenceId().equals(evidence)) {
            return hold;
        }
        if (hold.version() != expectedVersion || hold.clearance() != null) {
            throw new DomainException("Hold clearance conflicts with current version");
        }
        var cleared = holds.clear(hold, evidence, actor);
        recordRestriction(cleared, true);
        return cleared;
    }

    private void recordRestriction(ScopedHold hold, boolean cleared) {
        var scope = hold.scope();
        facts.restriction(scope.familyId(), scope.skuId(), scope.market(), scope.channel(), hold.id(), hold.version(), cleared);
    }

    @Transactional(readOnly = true)
    public Restriction restriction(Scope scope) {
        if (catalog.find(scope.familyId(), scope.skuId()).map(CatalogHoldTargetFacts.Target::legacyWithheld)
                .orElse(true) || holds.hasOverlap(scope, false)) {
            return Restriction.WITHHELD;
        }
        return Restriction.RECHECK_REQUIRED;
    }

    /** The scoped policy must supply fresh clearance before a previously held target can release. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireReleasePermitted(Scope scope) {
        if (lockTarget(scope).legacyWithheld() || holds.hasOverlap(scope, true)) {
            throw new DomainException("Release requires current restriction clearance");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNoActiveRestriction(Scope scope) {
        if (lockTarget(scope).legacyWithheld() || holds.hasOverlap(scope, false)) {
            throw new DomainException("Release has an active or unresolved restriction");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<HoldVersion> releaseVersions(Scope scope) {
        requireNoActiveRestriction(scope);
        return holds.overlappingVersions(scope);
    }

    private CatalogHoldTargetFacts.Target lockTarget(Scope scope) {
        if (!catalog.lockFamily(scope.familyId())) {
            throw new DomainException("Hold target is unavailable");
        }
        return catalog.find(scope.familyId(), scope.skuId())
                .orElseThrow(() -> new DomainException("Hold target is unavailable"));
    }
}
