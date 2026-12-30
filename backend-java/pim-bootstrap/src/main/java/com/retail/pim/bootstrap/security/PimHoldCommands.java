package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Isolated command adapter. The operator pins grants and synthetic evidence bindings. */
public final class PimHoldCommands {
    public enum Operation { PLACE, CLEAR }

    public record Grant(Actor actor, Scope scope, Operation operation) {}

    public record Evidence(UUID id, UUID holdId, Scope scope, Operation operation) {}

    public record Receipt(UUID holdId, long version, boolean cleared) {}

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final ScopedHoldService holds;
    private final Set<Grant> grants;
    private final Set<Evidence> evidenceBindings;

    public PimHoldCommands(PimJwtIdentity identity, PimCommandFailures failures, ScopedHoldService holds, Set<Grant> grants,
                           Set<Evidence> evidenceBindings) {
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.holds = holds;
        this.grants = Set.copyOf(grants);
        this.evidenceBindings = Set.copyOf(evidenceBindings);
    }

    public Receipt place(JwtAuthenticationToken authentication, UUID id, Scope scope, String reason, UUID evidence) {
        return failures.record(PimCommandFailures.Operation.HOLD_PLACE, identity, authentication,
                () -> placeChecked(authentication, id, scope, reason, evidence));
    }

    private Receipt placeChecked(JwtAuthenticationToken authentication, UUID id, Scope scope, String reason, UUID evidence) {
        Actor actor = authorize(authentication, id, scope, evidence, Operation.PLACE);
        return receipt(holds.place(id, scope, reason, evidence, actor));
    }

    public Receipt clear(JwtAuthenticationToken authentication, UUID id, Scope scope, long version, UUID evidence) {
        return failures.record(PimCommandFailures.Operation.HOLD_CLEAR, identity, authentication,
                () -> clearChecked(authentication, id, scope, version, evidence));
    }

    private Receipt clearChecked(JwtAuthenticationToken authentication, UUID id, Scope scope, long version, UUID evidence) {
        Actor actor = authorize(authentication, id, scope, evidence, Operation.CLEAR);
        return receipt(holds.clear(id, scope, version, evidence, actor));
    }

    private Actor authorize(JwtAuthenticationToken authentication, UUID id, Scope scope, UUID evidence,
                            Operation operation) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw denied();
        }
        var identityActor = identity.actor(authentication.getToken());
        if (identityActor.type() != ActorType.HUMAN
                || !identityActor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        var actor = new Actor(identityActor.issuer(), identityActor.subject());
        if (!grants.contains(new Grant(actor, scope, operation))
                || !evidenceBindings.contains(new Evidence(evidence, id, scope, operation))) {
            throw denied();
        }
        return actor;
    }

    private static Receipt receipt(ScopedHold hold) {
        return new Receipt(hold.id(), hold.version(), hold.clearance() != null);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Hold command is not permitted");
    }
}
