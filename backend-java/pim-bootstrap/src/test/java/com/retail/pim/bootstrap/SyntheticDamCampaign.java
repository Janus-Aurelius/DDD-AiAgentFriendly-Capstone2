package com.retail.pim.bootstrap;

import com.retail.pim.dam.domain.model.ReviewedAssetRights.Period;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.RightsState;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Scope;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Suitability;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Terms;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Common DAM-001/002/003 business cases. Binary fixtures are intentionally separate. */
final class SyntheticDamCampaign {
    static final String SKU = "LOCALE-SKU";
    static final String LOCALE = "vi-VN";
    static final Scope ORCHARD = new Scope("CAMPAIGN_MARKETING", "VN", "ONLINE", "synthetic-orchard");
    static final Scope HARBOR = new Scope("CAMPAIGN_MARKETING", "VN", "ONLINE", "synthetic-harbor");
    static final Period CAMPAIGN = period("2027-02-01T00:00:00Z", "2027-02-08T00:00:00Z");
    static final OffsetDateTime ASSESS_AT = OffsetDateTime.parse("2027-01-31T00:00:00Z");
    static final UUID HOLDER = UUID.fromString("b22634e9-a901-4bbc-af49-e1b144938921");
    static final UUID EVIDENCE = UUID.fromString("350ba13f-8a47-40af-b76a-4b09dceb18d1");

    record Case(UUID id, Terms terms, Suitability expected) {}

    static final List<Case> ASSETS = List.of(
            asset("fb558b11-9aba-4869-b04b-19ba4c8b17e1", "Orchard hero", ORCHARD, RightsState.VERIFIED,
                    "2027-02-08T00:00:00Z", Suitability.SUITABLE),
            asset("fb558b11-9aba-4869-b04b-19ba4c8b17e2", "Orchard short term", ORCHARD, RightsState.VERIFIED,
                    "2027-02-04T00:00:00Z", Suitability.OUTSIDE_INTERVAL),
            asset("fb558b11-9aba-4869-b04b-19ba4c8b17e3", "Harbor only", HARBOR, RightsState.VERIFIED,
                    "2027-02-09T00:00:00Z", Suitability.OUTSIDE_SCOPE),
            asset("fb558b11-9aba-4869-b04b-19ba4c8b17e4", "Unverified detail", ORCHARD, RightsState.UNVERIFIED,
                    "2027-02-09T00:00:00Z", Suitability.UNVERIFIED));

    private SyntheticDamCampaign() {}

    private static Case asset(String id, String title, Scope scope, RightsState state, String until, Suitability expected) {
        return new Case(UUID.fromString(id), new Terms(title, "Fictional studio declaration for DAM lab",
                HOLDER, "Synthetic Orchard Studio", state, scope, period("2027-02-01T00:00:00Z", until),
                state == RightsState.VERIFIED ? EVIDENCE : null), expected);
    }

    private static Period period(String from, String until) {
        return new Period(OffsetDateTime.parse(from), OffsetDateTime.parse(until));
    }
}
