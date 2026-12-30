package com.retail.pim.dam.domain.model;

import com.retail.pim.shared.exceptions.DomainException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Scoped DAM rights for the approved metadata-only workflow. */
public final class ReviewedAssetRights {
    public enum RightsState { VERIFIED, UNVERIFIED, WITHDRAWN }
    public enum Suitability { SUITABLE, UNVERIFIED, WITHDRAWN, OUTSIDE_SCOPE, OUTSIDE_INTERVAL }
    public enum Notice { EXPIRING, EXPIRED }

    public record Scope(String purpose, String market, String channel, String destination) {
        public Scope {
            purpose = text(purpose);
            market = text(market);
            channel = text(channel);
            destination = text(destination);
        }
    }

    /** Half-open UTC interval. Microsecond precision matches PostgreSQL's stored precision. */
    public record Period(OffsetDateTime from, OffsetDateTime until) {
        public Period {
            if (from == null || until == null || !until.isAfter(from)
                    || from.getNano() % 1000 != 0 || until.getNano() % 1000 != 0) {
                throw new DomainException("A valid half-open rights period is required");
            }
            from = from.withOffsetSameInstant(java.time.ZoneOffset.UTC);
            until = until.withOffsetSameInstant(java.time.ZoneOffset.UTC);
        }

        public boolean covers(Period requested) {
            return !requested.from().isBefore(from) && !requested.until().isAfter(until);
        }
    }

    public record Terms(String title, String provenance, UUID holderId, String holderName, RightsState state,
                        Scope scope, Period validity, UUID evidence) {
        public Terms {
            title = text(title);
            provenance = text(provenance);
            holderName = text(holderName);
            if (holderId == null || state == null || scope == null || validity == null
                    || (state != RightsState.UNVERIFIED && evidence == null)) {
                throw new DomainException("Complete reviewed licence terms are required");
            }
        }

        public Suitability assess(Scope requested, Period campaign) {
            if (state == RightsState.WITHDRAWN) {
                return Suitability.WITHDRAWN;
            }
            if (state == RightsState.UNVERIFIED) {
                return Suitability.UNVERIFIED;
            }
            if (!scope.equals(requested)) {
                return Suitability.OUTSIDE_SCOPE;
            }
            return validity.covers(campaign) ? Suitability.SUITABLE : Suitability.OUTSIDE_INTERVAL;
        }

        public boolean overlaps(Scope requested, Period period) {
            return state == RightsState.VERIFIED && scope.equals(requested)
                    && validity.from().isBefore(period.until()) && period.from().isBefore(validity.until());
        }

        public boolean coversInstant(Scope requested, OffsetDateTime at) {
            return state == RightsState.VERIFIED && scope.equals(requested)
                    && !at.isBefore(validity.from()) && at.isBefore(validity.until());
        }

        public Notice noticeAt(OffsetDateTime at, Duration window) {
            if (state != RightsState.VERIFIED) {
                return null;
            }
            if (!at.isBefore(validity.until())) {
                return Notice.EXPIRED;
            }
            return !at.isBefore(validity.from()) && !at.plus(window).isBefore(validity.until()) ? Notice.EXPIRING : null;
        }
    }

    public record Revision(UUID asset, UUID licence, long version, Terms terms, String reviewerIssuer,
                           String reviewerSubject, OffsetDateTime recordedAt) {}

    private ReviewedAssetRights() {}

    private static String text(String value) {
        if (value == null || value.isBlank() || value.length() > 500) {
            throw new DomainException("A bounded rights description or scope is required");
        }
        return value.strip();
    }
}
