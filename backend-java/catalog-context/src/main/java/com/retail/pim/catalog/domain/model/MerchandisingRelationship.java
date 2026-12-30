package com.retail.pim.catalog.domain.model;

import java.time.Instant;
import java.util.UUID;

/** Directed, advisory connection between independently governed Catalog SKUs. */
public final class MerchandisingRelationship {
    public enum Kind { ACCESSORY, ALTERNATIVE }
    public enum State { DRAFT, APPROVED, WITHDRAWN }

    public record Key(UUID source, UUID target, Kind kind) {}
    public record Revision(long version, State state, UUID evidenceId, String rationale,
                           String issuer, String subject, Instant recordedAt) {}

    private MerchandisingRelationship() {}
}
