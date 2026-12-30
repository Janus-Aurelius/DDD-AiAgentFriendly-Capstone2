package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.DamRightsLab;
import com.retail.pim.bootstrap.workers.DamRightsLab.Grant;
import com.retail.pim.dam.domain.model.DigitalAsset;
import com.retail.pim.dam.domain.model.Rendition;
import com.retail.pim.dam.domain.model.Rendition.RenditionType;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Period;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Revision;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.RightsState;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Suitability;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Terms;
import com.retail.pim.dam.domain.repository.DigitalAssetRepository;
import com.retail.pim.dam.domain.valueobjects.AssetMetadata;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.dam.infrastructure.persistence.ReviewedAssetStore;
import com.retail.pim.shared.exceptions.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.retail.pim.bootstrap.SyntheticDamCampaign.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DamRightsLabIT {
    private static final String ISSUER = "https://synthetic-dam.example.invalid";
    static final Actor REVIEWER = new Actor(ISSUER, "rights-steward", ActorType.HUMAN);
    static final Actor READER = new Actor(ISSUER, "campaign-requester", ActorType.HUMAN);
    static final Actor SCANNER = new Actor(ISSUER, "notice-worker", ActorType.MACHINE);
    private static final PimJwtIdentity IDENTITY = new PimJwtIdentity(ISSUER, "pim",
            Map.of("human-lab", ActorType.HUMAN, "machine-lab", ActorType.MACHINE));

    @Test
    void reconstructsRightsAndKeepsCampaignSuitabilityIndependentOfNotices() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("33-dam-reviewed-rights.sql");
            UUID expired = UUID.randomUUID();
            UUID active = UUID.randomUUID();
            UUID link = UUID.randomUUID();
            var legacyCreated = Instant.parse("2025-01-01T00:00:00Z");
            var legacyUpdated = Instant.parse("2025-01-02T00:00:00Z");
            var first = ASSETS.get(0);
            Revision approved;
            try (var app = database.startApplication()) {
                var lab = lab(app, ASSESS_AT.toInstant());
                assertThatThrownBy(() -> new Period(CAMPAIGN.until(), CAMPAIGN.from())).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.recordReview(token(READER), first.id(), 0, first.terms()))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> lab.assess(token(READER), first.id(), HARBOR, CAMPAIGN))
                        .isInstanceOf(AccessDeniedException.class);
                for (var fixture : ASSETS) {
                    assertThat(lab.recordReview(token(REVIEWER), fixture.id(), 0, fixture.terms()).version()).isEqualTo(1);
                    var assessment = lab.assess(token(READER), fixture.id(), ORCHARD, CAMPAIGN);
                    assertThat(assessment.result()).isEqualTo(fixture.expected());
                    assertThat(assessment.rightsInForceAtAssessment()).isFalse();
                }
                approved = lab.history(token(REVIEWER), first.id()).get(0);
                assertThatThrownBy(() -> lab.recordReview(token(REVIEWER), first.id(), 0, first.terms()))
                        .isInstanceOf(DomainException.class).hasMessage("DAM revision conflict");
                assertThatThrownBy(() -> lab.history(token(READER), first.id())).isInstanceOf(AccessDeniedException.class);
                var repository = app.getBean(DigitalAssetRepository.class);
                var rendition = new Rendition(UUID.randomUUID(), RenditionType.THUMBNAIL_100X100,
                        "https://example.invalid/historical-derivative", "png", 16, 16, 100);
                var metadata = new AssetMetadata(32, 32, "sRGB", null, "image/png", 200);
                repository.save(DigitalAsset.restore(expired, "legacy.png", "Historical", "https://example.invalid/legacy",
                        metadata, new DRMLicense("Synthetic legacy holder", legacyUpdated, "Historical", false),
                        false, legacyCreated, legacyUpdated, List.of(rendition), Set.of(link)));
                repository.save(DigitalAsset.restore(active, "legacy-active.png", "Legacy active",
                        "https://example.invalid/legacy-active", metadata, DRMLicense.perpetual("Synthetic holder"),
                        true, legacyCreated, legacyUpdated, List.of(), Set.of(link)));
            }
            try (var restarted = database.startApplication()) {
                var repository = restarted.getBean(DigitalAssetRepository.class);
                var historical = repository.findById(expired).orElseThrow();
                assertThat(historical.getCreatedAt()).isEqualTo(legacyCreated);
                assertThat(historical.getUpdatedAt()).isEqualTo(legacyUpdated);
                assertThat(historical.getLinkedProductIds()).containsExactly(link);
                assertThat(historical.getRenditions()).hasSize(1);
                assertThat(historical.getMetadata().getWidth()).isEqualTo(32);
                assertThat(historical.isActive()).isFalse();
                assertThat(historical.getDomainEvents()).isEmpty();
                assertThatThrownBy(() -> historical.linkToProduct(UUID.randomUUID(), "NEW", false))
                        .isInstanceOf(DomainException.class);
                var restoredActive = repository.findById(active).orElseThrow();
                assertThat(restoredActive.isActive()).isTrue();
                assertThat(restoredActive.getDomainEvents()).isEmpty();
                assertThat(restoredActive.getLinkedProductIds()).containsExactly(link);
                var jdbc = restarted.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM dam.outbox_event", Long.class)).isZero();

                var reopen = lab(restarted, ASSESS_AT.toInstant());
                assertThat(reopen.history(token(REVIEWER), first.id())).containsExactly(approved);
                var nearExpiry = lab(restarted, first.terms().validity().until().minusHours(1).toInstant());
                assertThat(nearExpiry.assess(token(READER), first.id(), ORCHARD, CAMPAIGN).rightsInForceAtAssessment()).isTrue();
                new TransactionTemplate(restarted.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
                    assertThat(nearExpiry.scan(token(SCANNER), first.id())).isTrue();
                    status.setRollbackOnly();
                });
                assertThat(nearExpiry.scan(token(SCANNER), first.id())).isTrue();
                assertThat(nearExpiry.scan(token(SCANNER), first.id())).isFalse();
                var atExpiry = lab(restarted, first.terms().validity().until().toInstant());
                assertThat(atExpiry.assess(token(READER), first.id(), ORCHARD, CAMPAIGN).rightsInForceAtAssessment()).isFalse();
                assertThat(atExpiry.scan(token(SCANNER), first.id())).isTrue();
                assertThat(atExpiry.scan(token(SCANNER), first.id())).isFalse();
                assertThat(jdbc.queryForList("SELECT kind FROM dam.reviewed_licence_notice ORDER BY recorded_at",
                        String.class)).containsExactly("EXPIRING", "EXPIRED");

                Terms terms = first.terms();
                var withdrawn = new Terms(terms.title(), terms.provenance(), terms.holderId(), terms.holderName(),
                        RightsState.WITHDRAWN, terms.scope(), terms.validity(), terms.evidence());
                var second = atExpiry.recordReview(token(REVIEWER), first.id(), 1, withdrawn);
                assertThat(second.licence()).isEqualTo(approved.licence());
                assertThat(atExpiry.assess(token(READER), first.id(), ORCHARD, CAMPAIGN).result())
                        .isEqualTo(Suitability.WITHDRAWN);
                assertThat(atExpiry.history(token(REVIEWER), first.id())).containsExactly(approved, second);
            }
        }
    }

    static DamRightsLab lab(ApplicationContext app, Instant now) {
        return lab(app, Clock.fixed(now, ZoneOffset.UTC));
    }

    static DamRightsLab lab(ApplicationContext app, Clock clock) {
        var scope = new Grant(REVIEWER, SCANNER, Set.of(READER), Set.of(EVIDENCE), ORCHARD);
        var grants = ASSETS.stream().collect(Collectors.toMap(SyntheticDamCampaign.Case::id, fixture -> scope));
        return new DamRightsLab(IDENTITY, new ReviewedAssetStore(app.getBean(JdbcTemplate.class)),
                app.getBean(PlatformTransactionManager.class), grants, clock);
    }

    static JwtAuthenticationToken token(Actor actor) {
        return (JwtAuthenticationToken) IDENTITY.authenticationConverter().convert(
                Jwt.withTokenValue("synthetic-dam").header("alg", "RS256").issuer(ISSUER)
                        .subject(actor.subject()).claim("azp", actor.type() == ActorType.HUMAN ? "human-lab" : "machine-lab").build());
    }
}
