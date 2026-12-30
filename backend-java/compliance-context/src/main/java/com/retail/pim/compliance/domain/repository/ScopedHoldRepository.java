package com.retail.pim.compliance.domain.repository;

import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScopedHoldRepository {
    boolean insertIfAbsent(UUID id, Scope scope, String reason, UUID evidence, Actor actor);

    Optional<ScopedHold> lock(UUID id);

    ScopedHold clear(ScopedHold hold, UUID evidence, Actor actor);

    record HoldVersion(UUID id, long version) {}

    List<HoldVersion> overlappingVersions(Scope scope);

    boolean hasOverlap(Scope scope, boolean includeCleared);
}
