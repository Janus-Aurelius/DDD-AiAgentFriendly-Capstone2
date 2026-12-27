package com.retail.pim.compliance.domain.model;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

public record ScopedHold(UUID id, Scope scope, String reason, UUID evidenceId, Actor placedBy,
                         Instant placedAt, long version, Clearance clearance) {
    public record Actor(String issuer, String subject) {
        public Actor {
            issuer = requiredText(issuer);
            subject = requiredText(subject);
        }
    }

    /** Null optional dimensions denote an unqualified target. */
    public record Scope(UUID familyId, UUID skuId, String lot, String market, String channel) {
        public Scope {
            Objects.requireNonNull(familyId, "Family ID is required");
            lot = optionalText(lot);
            market = scopeCode(market);
            channel = scopeCode(channel);
            if (lot != null && skuId == null) {
                throw new IllegalArgumentException("Lot scope requires a SKU ID");
            }
        }
    }

    public record Clearance(Actor actor, UUID evidenceId, Instant at) {}

    private static String optionalText(String value) {
        return value == null ? null : requiredText(value).trim();
    }

    private static String scopeCode(String value) {
        return value == null ? null : requiredText(value).trim().toUpperCase(Locale.ROOT);
    }

    private static String requiredText(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Blank hold scope or identity value");
        }
        return value;
    }
}
