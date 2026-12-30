package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.bootstrap.workers.ReviewedLocalizationLab;
import com.retail.pim.bootstrap.workers.ReviewedLocalizationLab.Grants;
import com.retail.pim.bootstrap.workers.ReviewedLocalizationLab.Measurement;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.Pin;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.Revision;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.State;
import com.retail.pim.shared.exceptions.DomainException;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.retail.pim.bootstrap.ChannelPublicationLabIT.FIELDS;
import static com.retail.pim.bootstrap.ChannelPublicationLabIT.publish;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewedLocalizationLabIT {
    private static final String ISSUER = "https://synthetic-localization.example.invalid";
    static final Actor AUTHOR = new Actor(ISSUER, "translator", ActorType.HUMAN);
    static final Actor REVIEWER = new Actor(ISSUER, "reviewer", ActorType.HUMAN);
    static final Actor PUBLISHER = new Actor(ISSUER, "publisher", ActorType.HUMAN);
    static final Actor CONSUMER = new Actor(ISSUER, "localized-read", ActorType.MACHINE);
    static final PimJwtIdentity IDENTITY = new PimJwtIdentity(ISSUER, "pim",
            Map.of("human-lab", ActorType.HUMAN, "machine-lab", ActorType.MACHINE));
    static final Measurement EQUIVALENT = new Measurement(BigDecimal.TEN, "mm");

    @Test
    void publishesReviewedRepresentationAndReplaysWithoutRehydrationSideEffects() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (var script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "32-localization-reviewed-release.sql")) {
                database.applyScript(script);
            }
            var evidence = UUID.randomUUID();
            var grants = new Grants(AUTHOR, REVIEWER, PUBLISHER, CONSUMER, Set.of(evidence));
            Pin pin;
            UUID original;
            UUID corrected;
            List<Revision> historical;
            try (var app = start(database)) {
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
                catalog.addVariant(target.familyId(), new Variant(target.skuId(), "LOCALE-SKU", "Synthetic SKU",
                        BigDecimal.ONE, "USD", new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                        BigDecimal.ONE, "cm"), FIELDS, List.of(DigitalAsset.primaryImage("https://example.invalid/item.png")), true));
                var release = publish(app, catalog, target, 1);
                pin = new Pin(UUID.randomUUID(), target.familyId(), target.skuId(), release.id(), release.version(),
                        "VN", "ONLINE", "vi-VN", 1);
                var lab = lab(app, pin, grants);
                assertThatThrownBy(() -> lab.draft(token(CONSUMER), 0, "Mô tả", EQUIVALENT, evidence))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> lab.draft(token(AUTHOR), 0, "Mô tả",
                        new Measurement(BigDecimal.TEN, "kg"), evidence)).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.draft(token(AUTHOR), 0, "Mô tả",
                        new Measurement(BigDecimal.ONE, "mm"), evidence)).isInstanceOf(DomainException.class);
                assertThat(lab.draft(token(AUTHOR), 0, "Mô tả sản phẩm", EQUIVALENT, evidence)).isEqualTo(1);
                assertThatThrownBy(() -> lab.publish(token(PUBLISHER), 1)).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.review(token(AUTHOR), 1)).isInstanceOf(AccessDeniedException.class);
                assertThat(lab.review(token(REVIEWER), 1)).isEqualTo(2);
                assertThatThrownBy(() -> lab.draft(token(AUTHOR), 1, "Thay đổi cũ", EQUIVALENT, evidence))
                        .isInstanceOf(DomainException.class);
                original = lab.publish(token(PUBLISHER), 2);

                assertThat(lab.draft(token(AUTHOR), 3, "Mô tả đã chỉnh sửa", EQUIVALENT, evidence)).isEqualTo(4);
                assertThat(lab.review(token(REVIEWER), 4)).isEqualTo(5);
                corrected = lab.publish(token(PUBLISHER), 5);
                assertThatThrownBy(() -> lab.consume(token(AUTHOR), corrected)).isInstanceOf(AccessDeniedException.class);
                // Roll back receipt and effect together, then replay in another transaction.
                new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
                    assertThat(lab.consume(token(CONSUMER), corrected)).isTrue();
                    status.setRollbackOnly();
                });
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_delivery", Long.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_consumer_projection", Long.class)).isZero();
                assertThat(lab.read(token(CONSUMER))).isEmpty();
                assertThat(lab.consume(token(CONSUMER), corrected)).isTrue();
                assertThat(lab.consume(token(CONSUMER), original)).isTrue();
                var representation = lab.read(token(CONSUMER)).orElseThrow();
                assertThat(representation.pin()).isEqualTo(pin);
                assertThat(representation.version()).isEqualTo(6);
                assertThat(representation.description()).isEqualTo("Mô tả đã chỉnh sửa");
                assertThat(lab.consume(token(CONSUMER), corrected)).isFalse();
                assertThat(jdbc.queryForObject("SELECT version FROM localization.reviewed_consumer_projection",
                        Long.class)).isEqualTo(6);
                historical = lab.history(token(REVIEWER));
                assertThat(historical).extracting(Revision::state).containsExactly(
                        State.DRAFT, State.REVIEWED, State.PUBLISHED, State.DRAFT, State.REVIEWED, State.PUBLISHED);
                assertThat(historical.get(2).description()).isEqualTo("Mô tả sản phẩm");
                assertThat(historical.get(5).lengthMm()).isEqualByComparingTo(BigDecimal.TEN);
                assertThat(app.getBean(CatalogReleaseHistory.class).current(target.familyId(), "VN", "ONLINE")).contains(release);
            }
            try (var restarted = start(database)) {
                var lab = lab(restarted, pin, grants);
                assertThat(lab.history(token(REVIEWER))).isEqualTo(historical);
                assertThat(lab.consume(token(CONSUMER), corrected)).isFalse();
                var jdbc = restarted.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_outbox", Long.class)).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_delivery", Long.class)).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_consumer_projection",
                        Long.class)).isEqualTo(1);

                var target = new Target(pin.family(), pin.sku());
                publish(restarted, restarted.getBean(ProductLifecycleService.class), target, 2);
                assertThat(lab.read(token(CONSUMER))).isEmpty();
                assertThat(lab.draft(token(AUTHOR), 6, "Bản lịch sử", EQUIVALENT, evidence)).isEqualTo(7);
                assertThat(lab.review(token(REVIEWER), 7)).isEqualTo(8);
                assertThatThrownBy(() -> lab.publish(token(PUBLISHER), 8)).isInstanceOf(DomainException.class);

                var current = restarted.getBean(CatalogReleaseHistory.class).current(pin.family(), "VN", "ONLINE").orElseThrow();
                var rebound = new Pin(pin.item(), pin.family(), pin.sku(), current.id(), current.version(),
                        "VN", "ONLINE", "vi-VN", 1);
                assertThat(lab(restarted, rebound, grants).read(token(CONSUMER))).isEmpty();
                assertThat(lab(restarted, rebound, grants).consume(token(CONSUMER), original)).isFalse();
                var newPin = new Pin(UUID.randomUUID(), pin.family(), pin.sku(), current.id(), current.version(),
                        "VN", "ONLINE", "vi-VN", 1);
                var newLab = lab(restarted, newPin, grants);
                newLab.draft(token(AUTHOR), 0, "Mô tả mới", EQUIVALENT, evidence);
                newLab.review(token(REVIEWER), 1);
                restarted.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(pin.family(), pin.sku(), null, "VN", "ONLINE"),
                        "Synthetic hold", UUID.randomUUID(), new ScopedHold.Actor(ISSUER, "compliance"));
                assertThatThrownBy(() -> newLab.publish(token(PUBLISHER), 2)).isInstanceOf(DomainException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM localization.reviewed_outbox", Long.class)).isEqualTo(2);
            }
        }
    }

    static ReviewedLocalizationLab lab(ApplicationContext app, Pin pin, Grants grants) {
        return new ReviewedLocalizationLab(IDENTITY, app.getBean(CatalogReleaseHistory.class),
                ScopedPolicyAssessmentIT.availability(app, Set.of(new Target(pin.family(), pin.sku()))),
                new ReviewedLocaleStore(app.getBean(JdbcTemplate.class)), app.getBean(PlatformTransactionManager.class), pin, grants);
    }

    static org.springframework.context.ConfigurableApplicationContext start(PostgresTestDatabase database) {
        return database.startApplication(context -> TestPropertyValues.of("pim.recovery.scoped-policy=true",
                "pim.recovery.scoped-holds=true", "pim.recovery.fact-outbox=true").applyTo(context));
    }

    static JwtAuthenticationToken token(Actor actor) {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").issuer(ISSUER).subject(actor.subject())
                .claim("azp", actor.type() == ActorType.HUMAN ? "human-lab" : "machine-lab").build();
        return (JwtAuthenticationToken) IDENTITY.authenticationConverter().convert(jwt);
    }
}
