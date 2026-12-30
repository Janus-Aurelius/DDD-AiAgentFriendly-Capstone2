package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.CampaignBinaryLabIT.TerminalChange;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.workers.CampaignAssetsLab;
import com.retail.pim.bootstrap.workers.CampaignAssetsLab.Distribution;
import com.retail.pim.bootstrap.workers.CommercialReadinessLab.Binding;
import com.retail.pim.bootstrap.workers.DamRightsLab;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.bootstrap.workers.ReviewedLocalizationLab;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Pin;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Reference;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Role;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.RightsState;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Suitability;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Terms;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import static com.retail.pim.bootstrap.ChannelPublicationLabIT.FIELDS;
import static com.retail.pim.bootstrap.ChannelPublicationLabIT.publish;
import static com.retail.pim.bootstrap.SyntheticDamCampaign.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CampaignAssetsLabIT {
    private static final Actor PRODUCER = ChannelPublicationLabIT.machine("synthetic-campaign-erp");
    private static final Key COMMERCIAL = new Key("synthetic-campaign-erp", ORCHARD.destination(), "LOCALE-1");

    @Test
    void composesPinnedReleaseAndRegionalEvidenceWithLiveAssetRights() throws Exception {
        verifyCampaign(null, TerminalChange.FULL_LIFECYCLE);
    }

    void verifyCampaign(CampaignBinaryLabIT binaries, TerminalChange terminalChange) throws Exception {
        var at = new AtomicReference<>(ASSESS_AT.toInstant());
        var clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(instant(), zone); }
            @Override public Instant instant() { return at.get(); }
        };
        var source = new SyntheticCommercialProvider(clock);
        var primary = ASSETS.get(0);
        var shortTerm = ASSETS.get(1);
        var candidates = ASSETS.stream().collect(Collectors.toMap(SyntheticDamCampaign.Case::id,
                asset -> asset.equals(primary) ? Role.PRIMARY : Role.GALLERY));
        Pin pin;
        ReviewedLocaleStore.Pin regional;
        List<Reference> historical;
        CatalogReleaseHistory.Release immutableRelease;
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (var script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "28-syndication-publication-feedback.sql",
                    "29-syndication-commercial-readiness.sql", "32-localization-reviewed-release.sql",
                    "33-dam-reviewed-rights.sql", "34-catalog-campaign-assets.sql")) {
                database.applyScript(script);
            }
            if (binaries != null) {
                database.applyScript("35-dam-campaign-binaries.sql");
            }
            try (var app = ReviewedLocalizationLabIT.start(database)) {
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("LOCALE-LAB", "Synthetic locale", "")).getId();
                app.getBean(CategorySchemaService.class).publish(category, 0,
                        Map.of("approved", new Definition(Type.BOOLEAN, null, true, null, Set.of())));
                app.getBean(ComplianceRuleRepository.class).save(new ComplianceRule("LOCALE-LAB", "Lab approval",
                        null, 20, RuleSeverity.BLOCKING, RuleScope.of(List.of("LOCALE-LAB"), List.of("VN"),
                        List.of("ONLINE")), "{\"==\":[{\"var\":\"approved\"},true]}", "Approval required", true));
                var catalog = app.getBean(ProductLifecycleService.class);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand("LOCALE", "Synthetic SKU",
                        "Base description", category, FIELDS, null));
                var target = new Target(family.getId(), UUID.randomUUID());
                catalog.addVariant(target.familyId(), new Variant(target.skuId(), SKU, "Synthetic SKU",
                        BigDecimal.ONE, "USD", new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                        BigDecimal.ONE, "cm"), FIELDS, List.of(DigitalAsset.primaryImage("https://example.invalid/item.png")), true));
                immutableRelease = publish(app, catalog, target, 1);
                regional = new ReviewedLocaleStore.Pin(UUID.randomUUID(), target.familyId(), target.skuId(),
                        immutableRelease.id(), immutableRelease.version(), ORCHARD.market(), ORCHARD.channel(), LOCALE, 1);
                var localization = localization(app, regional);
                localization.draft(localeToken(ReviewedLocalizationLabIT.AUTHOR), 0, "Mô tả sản phẩm",
                        ReviewedLocalizationLabIT.EQUIVALENT, EVIDENCE);
                localization.review(localeToken(ReviewedLocalizationLabIT.REVIEWER), 1);
                UUID localizedEvent = localization.publish(localeToken(ReviewedLocalizationLabIT.PUBLISHER), 2);
                localization.consume(localeToken(ReviewedLocalizationLabIT.CONSUMER), localizedEvent);

                var rights = DamRightsLabIT.lab(app, clock);
                for (var asset : ASSETS) {
                    rights.recordReview(rightsToken(DamRightsLabIT.REVIEWER), asset.id(), 0, asset.terms());
                }
                refreshCommercial(app, target, source, clock);
                pin = new Pin(UUID.randomUUID(), target.familyId(), target.skuId(), immutableRelease.id(),
                        immutableRelease.version(), regional.item(), 3, LOCALE, ORCHARD.market(), ORCHARD.channel(),
                        ORCHARD.destination(), ORCHARD.purpose(), CAMPAIGN.from(), CAMPAIGN.until());
                var campaign = assemble(app, pin, regional, target, candidates, clock);
                assertThatThrownBy(() -> campaign.associate(rightsToken(DamRightsLabIT.READER), 0, candidates))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> campaign.associate(localeToken(ReviewedLocalizationLabIT.AUTHOR), 0,
                        Map.of(UUID.randomUUID(), Role.PRIMARY))).isInstanceOf(AccessDeniedException.class);
                assertThat(campaign.associate(localeToken(ReviewedLocalizationLabIT.AUTHOR), 0, candidates)).isEqualTo(1);
                assertThatThrownBy(() -> campaign.approve(localeToken(ReviewedLocalizationLabIT.REVIEWER), 0))
                        .isInstanceOf(DomainException.class);
                assertThat(campaign.approve(localeToken(ReviewedLocalizationLabIT.REVIEWER), 1)).isEqualTo(2);
                assertThatThrownBy(() -> campaign.associate(localeToken(ReviewedLocalizationLabIT.AUTHOR), 2, candidates))
                        .isInstanceOf(DomainException.class);
                historical = campaign.historical(localeToken(ReviewedLocalizationLabIT.REVIEWER), 2);
                var prospective = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                assertThat(prospective.publicationReady()).isFalse();
                assertThat(result(prospective, primary).suitability().result()).isEqualTo(Suitability.SUITABLE);
                if (binaries != null) {
                    binaries.beforeValidity(app, campaign, pin, clock);
                }
                at.set(CAMPAIGN.from().toInstant());
                refreshCommercial(app, target, source, clock);
                var current = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                assertThat(current.publicationReady()).isTrue();
                assertThat(current.regional().orElseThrow().description()).isEqualTo("Mô tả sản phẩm");
                ASSETS.forEach(asset -> assertThat(result(current, asset).suitability().result()).isEqualTo(asset.expected()));
                assertThat(result(current, shortTerm).distribution()).isEqualTo(Distribution.ALLOWED);
                assertThat(result(current, ASSETS.get(2)).distribution()).isEqualTo(Distribution.CANDIDATE_ONLY);
                assertThat(result(current, ASSETS.get(3)).reference().approved()).isFalse();
                if (binaries != null) {
                    binaries.duringValidity(app, campaign, pin, clock);
                }
            }

            try (var app = ReviewedLocalizationLabIT.start(database)) {
                var target = new Target(pin.family(), pin.sku());
                var campaign = assemble(app, pin, regional, target, candidates, clock);
                assertThat(campaign.historical(localeToken(ReviewedLocalizationLabIT.REVIEWER), 2)).isEqualTo(historical);
                if (binaries != null) {
                    binaries.afterRestart(app, campaign, pin, clock);
                    if (terminalChange == TerminalChange.HOLD) {
                        placeHold(app, pin);
                        assertThat(campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER)).currentProductReady())
                                .isFalse();
                        binaries.withheld(app, campaign, pin, clock);
                        return;
                    }
                    if (terminalChange == TerminalChange.RIGHTS_WITHDRAWAL) {
                        withdrawPrimary(app, clock, primary);
                        var changed = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                        assertThat(changed.currentProductReady()).isTrue();
                        assertThat(result(changed, primary).distribution()).isEqualTo(Distribution.RIGHTS_REVISION_CHANGED);
                        binaries.withheld(app, campaign, pin, clock);
                        assertThat(campaign.historical(localeToken(ReviewedLocalizationLabIT.REVIEWER), 2)).isEqualTo(historical);
                        return;
                    }
                }
                at.set(shortTerm.terms().validity().until().toInstant());
                refreshCommercial(app, target, source, clock);
                var optionalExpired = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                assertThat(optionalExpired.publicationReady()).isTrue();
                assertThat(result(optionalExpired, shortTerm).distribution()).isEqualTo(Distribution.RIGHTS_UNAVAILABLE);
                assertThat(optionalExpired.currentProductReady()).isTrue();
                if (binaries != null) {
                    binaries.optionalExpired(app, campaign, pin, clock);
                }

                at.set(primary.terms().validity().until().toInstant());
                refreshCommercial(app, target, source, clock);
                var requiredExpired = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                assertThat(requiredExpired.currentProductReady()).isTrue();
                assertThat(requiredExpired.publicationReady()).isFalse();
                assertThat(result(requiredExpired, primary).distribution()).isEqualTo(Distribution.RIGHTS_UNAVAILABLE);
                if (binaries != null) {
                    binaries.withheld(app, campaign, pin, clock);
                }

                withdrawPrimary(app, clock, primary);
                var withdrawn = result(campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER)), primary);
                assertThat(withdrawn.distribution()).isEqualTo(Distribution.RIGHTS_REVISION_CHANGED);
                assertThat(withdrawn.suitability().result()).isEqualTo(Suitability.WITHDRAWN);
                assertThat(withdrawn.reference().assetVersion()).isEqualTo(1);
                if (binaries != null) {
                    binaries.withheld(app, campaign, pin, clock);
                    binaries.interruptCleanup(app, campaign, pin, clock, at);
                }

                var releases = app.getBean(CatalogReleaseHistory.class);
                assertThat(releases.find(pin.family(), 1)).contains(immutableRelease);
                publish(app, app.getBean(ProductLifecycleService.class), target, 2);
                var superseded = campaign.current(localeToken(ReviewedLocalizationLabIT.PUBLISHER));
                assertThat(superseded.currentProductReady()).isFalse();
                assertThat(superseded.regional()).isEmpty();
                placeHold(app, pin);
                if (binaries != null) {
                    binaries.withheld(app, campaign, pin, clock);
                }
                assertThat(ScopedPolicyAssessmentIT.availability(app, Set.of(target)).check(target, pin.market(), pin.channel()))
                        .isEqualTo(com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Eligibility.UNAVAILABLE);
                assertThat(campaign.historical(localeToken(ReviewedLocalizationLabIT.REVIEWER), 2)).isEqualTo(historical);
                assertThat(releases.find(pin.family(), 1)).contains(immutableRelease);
            }
        }
    }

    private static void withdrawPrimary(ApplicationContext app, Clock clock, SyntheticDamCampaign.Case primary) {
        Terms terms = primary.terms();
        DamRightsLabIT.lab(app, clock).recordReview(rightsToken(DamRightsLabIT.REVIEWER), primary.id(), 1,
                new Terms(terms.title(), terms.provenance(), terms.holderId(), terms.holderName(),
                        RightsState.WITHDRAWN, terms.scope(), terms.validity(), terms.evidence()));
    }

    private static void placeHold(ApplicationContext app, Pin pin) {
        app.getBean(ScopedHoldService.class).place(UUID.randomUUID(), new ScopedHold.Scope(pin.family(),
                pin.sku(), null, pin.market(), pin.channel()), "Synthetic hold", UUID.randomUUID(),
                new ScopedHold.Actor("synthetic", "steward"));
    }

    private static CampaignAssetsLab.AssetResult result(CampaignAssetsLab.Campaign campaign, SyntheticDamCampaign.Case fixture) {
        return campaign.assets().stream().filter(value -> value.reference().asset().equals(fixture.id())).findFirst().orElseThrow();
    }

    private static ReviewedLocalizationLab localization(ApplicationContext app, ReviewedLocaleStore.Pin pin) {
        return ReviewedLocalizationLabIT.lab(app, pin, new ReviewedLocalizationLab.Grants(ReviewedLocalizationLabIT.AUTHOR,
                ReviewedLocalizationLabIT.REVIEWER, ReviewedLocalizationLabIT.PUBLISHER, ReviewedLocalizationLabIT.CONSUMER,
                Set.of(EVIDENCE)));
    }

    private static void refreshCommercial(ApplicationContext app, Target target, SyntheticCommercialProvider source, Clock clock) {
        source.update(COMMERCIAL, BigDecimal.TEN, "USD", 0);
        source.send(commercial(app, target, clock), ChannelPublicationLabIT.token(PRODUCER), COMMERCIAL);
    }

    private static com.retail.pim.bootstrap.workers.CommercialReadinessLab commercial(ApplicationContext app,
                                                                                     Target target, Clock clock) {
        return CommercialReadinessLabIT.readiness(app, target, Map.of(COMMERCIAL,
                new Binding(target, "USD", PRODUCER, ChannelPublicationLabIT.READER)), clock);
    }

    private static CampaignAssetsLab assemble(ApplicationContext app, Pin pin, ReviewedLocaleStore.Pin regional,
                                              Target target, Map<UUID, Role> candidates, Clock clock) {
        return new CampaignAssetsLab(ReviewedLocalizationLabIT.IDENTITY, new CampaignAssetStore(app.getBean(JdbcTemplate.class)),
                DamRightsLabIT.lab(app, clock), localization(app, regional), commercial(app, target, clock),
                rightsToken(DamRightsLabIT.READER), localeToken(ReviewedLocalizationLabIT.CONSUMER),
                ChannelPublicationLabIT.token(ChannelPublicationLabIT.READER), app.getBean(PlatformTransactionManager.class),
                pin, COMMERCIAL, new CampaignAssetsLab.Grants(ReviewedLocalizationLabIT.AUTHOR, ReviewedLocalizationLabIT.REVIEWER,
                ReviewedLocalizationLabIT.PUBLISHER, candidates));
    }

    private static org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken localeToken(Actor actor) {
        return ReviewedLocalizationLabIT.token(actor);
    }

    private static org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken rightsToken(Actor actor) {
        return DamRightsLabIT.token(actor);
    }
}
