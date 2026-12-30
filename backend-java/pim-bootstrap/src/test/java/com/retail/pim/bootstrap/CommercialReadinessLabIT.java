package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.CommercialReadinessLab;
import com.retail.pim.bootstrap.workers.CommercialReadinessLab.Binding;
import com.retail.pim.bootstrap.workers.CommercialReadinessLab.Reason;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Receipt;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Outcome;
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
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import static com.retail.pim.bootstrap.ChannelPublicationLabIT.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommercialReadinessLabIT {
    @Test
    void reconcilesStatefulSourceAfterColdStartOutageAndHold() throws Exception {
        var time = new AtomicReference<>(Instant.parse("2026-12-01T00:00:00Z"));
        var sourceClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(instant(), zone); }
            @Override public Instant instant() { return time.get(); }
        };
        var provider = new SyntheticCommercialProvider(sourceClock);
        var producer = machine("synthetic-erp-oms");
        var producerToken = token(producer);
        var reader = token(READER);
        var orchard = new Key("synthetic-erp-oms", ORCHARD, "EXTERNAL-1");
        var harbor = new Key("synthetic-erp-oms", HARBOR, "EXTERNAL-1");
        var initial = provider.update(orchard, BigDecimal.TEN, "USD", 8);
        provider.update(harbor, BigDecimal.TEN, "USD", 0);
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (var script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "28-syndication-publication-feedback.sql",
                    "29-syndication-commercial-readiness.sql")) {
                database.applyScript(script);
            }
            Map<Key, Binding> bindings;
            Target target;
            try (var app = database.startApplication(ctx -> TestPropertyValues.of(
                    "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                    "pim.recovery.fact-outbox=true").applyTo(ctx))) {
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("COMMERCIAL-LAB", "Synthetic commercial", "")).getId();
                app.getBean(CategorySchemaService.class).publish(category, 0,
                        Map.of("approved", new Definition(Type.BOOLEAN, null, true, null, Set.of())));
                app.getBean(ComplianceRuleRepository.class).save(new ComplianceRule("COMMERCIAL-LAB", "Lab approval",
                        null, 20, RuleSeverity.BLOCKING, RuleScope.of(List.of("COMMERCIAL-LAB"), List.of("VN"),
                        List.of("ONLINE")), "{\"==\":[{\"var\":\"approved\"},true]}", "Approval required", true));
                var catalog = app.getBean(ProductLifecycleService.class);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand("COMMERCIAL", "Synthetic commercial",
                        "", category, FIELDS, null));
                target = new Target(family.getId(), UUID.randomUUID());
                var binding = new Binding(target, "USD", producer, READER);
                bindings = Map.of(orchard, binding, harbor, binding);
                var readiness = readiness(app, target, bindings, sourceClock);
                assertThat(provider.send(readiness, producerToken, orchard)).isEqualTo(Receipt.RECORDED);
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.CATALOG_UNAVAILABLE);
                assertThatThrownBy(() -> readiness.receive(reader, orchard, initial)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> readiness.receive(producerToken, new Key("synthetic-erp-oms", ORCHARD, "UNKNOWN"),
                        initial)).isInstanceOf(AccessDeniedException.class);

                catalog.addVariant(family.getId(), new Variant(target.skuId(), "COMMERCIAL-SKU", "Synthetic SKU",
                        BigDecimal.ONE, "USD", new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                        BigDecimal.ONE, "cm"), FIELDS, List.of(DigitalAsset.primaryImage("https://example.invalid/item.png")), true));
                var release = publish(app, catalog, target, 1);
                assertThat(readiness.current(reader, harbor).reason()).isEqualTo(Reason.MISSING);
                assertThat(readiness.current(reader, orchard).publicationReady()).isTrue();
                assertThat(readiness.current(reader, orchard).purchaseCandidate()).isFalse();
                var evidence = UUID.randomUUID();
                var listing = assembly(app, target, evidence);
                var attempt = listing.submit(token(SENDER), ORCHARD, target, release.id(), release.version(), UUID.randomUUID());
                listing.receive(token(ORCHARD_REPORTER), ORCHARD,
                        feedback(attempt.requestId(), Outcome.ACCEPTED, evidence, OffsetDateTime.now(sourceClock)));
                assertThat(readiness.current(reader, orchard).purchaseCandidate()).isTrue();
                provider.send(readiness, producerToken, harbor);
                assertThat(readiness.current(reader, harbor).publicationReady()).isTrue();
                assertThat(readiness.current(reader, harbor).purchaseCandidate()).isFalse();

                provider.update(orchard, BigDecimal.valueOf(12), "USD", 0);
                provider.send(readiness, producerToken, orchard);
                assertThat(readiness.current(reader, orchard).publicationReady()).isTrue();
                assertThat(readiness.current(reader, orchard).purchaseCandidate()).isFalse();
                var delayed = provider.update(orchard, BigDecimal.valueOf(12), "USD", 1);
                provider.update(orchard, BigDecimal.valueOf(13), "USD", 9);
                provider.send(readiness, producerToken, orchard);
                assertThat(provider.replay(readiness, producerToken, orchard, delayed)).isEqualTo(Receipt.RECORDED);
                assertThat(provider.send(readiness, producerToken, orchard)).isEqualTo(Receipt.DUPLICATE);
                assertThat(readiness.current(reader, orchard).sourceVersion()).isEqualTo(4);
                assertThat(readiness.current(reader, orchard).purchaseCandidate()).isTrue();

                provider.update(orchard, null, "USD", 9);
                provider.send(readiness, producerToken, orchard);
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.INVALID);
                provider.update(orchard, BigDecimal.valueOf(-1), "USD", 9);
                provider.send(readiness, producerToken, orchard);
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.INVALID);
                provider.update(orchard, BigDecimal.TEN, "EUR", 9);
                provider.send(readiness, producerToken, orchard);
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.INVALID);
                assertThat(readiness.current(reader, harbor).publicationReady()).isTrue();
                provider.update(orchard, BigDecimal.TEN, "USD", 9);
                provider.send(readiness, producerToken, orchard);

                provider.setOnline(false);
                assertThatThrownBy(() -> provider.send(readiness, producerToken, orchard)).isInstanceOf(IllegalStateException.class);
                time.updateAndGet(now -> now.plusSeconds(301));
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.STALE);
            }
            try (var restarted = database.startApplication(ctx -> TestPropertyValues.of(
                    "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                    "pim.recovery.fact-outbox=true").applyTo(ctx))) {
                var readiness = readiness(restarted, target, bindings, sourceClock);
                assertThat(readiness.current(reader, orchard).reason()).isEqualTo(Reason.STALE);
                provider.setOnline(true);
                assertThat(provider.send(readiness, producerToken, orchard)).isEqualTo(Receipt.DUPLICATE);
                provider.update(orchard, BigDecimal.TEN, "USD", 5);
                assertThat(provider.send(readiness, producerToken, orchard)).isEqualTo(Receipt.RECORDED);
                assertThat(readiness.current(reader, orchard).purchaseCandidate()).isTrue();
                restarted.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE"),
                        "Synthetic compliance hold", UUID.randomUUID(), new ScopedHold.Actor("synthetic", "steward"));
                var held = readiness.current(reader, orchard);
                assertThat(held.reason()).isEqualTo(Reason.CATALOG_UNAVAILABLE);
                assertThat(held.purchaseCandidate()).isFalse();
                assertThat(held.sourceVersion()).isEqualTo(9);
                var jdbc = restarted.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.commercial_observation", Long.class))
                        .isEqualTo(10);
                assertThat(jdbc.queryForObject("""
                        SELECT reason FROM syndication.commercial_readiness_evaluation WHERE id = ?
                        """, String.class, held.evaluationId())).isEqualTo("CATALOG_UNAVAILABLE");
                assertThat(jdbc.queryForObject("SELECT price FROM catalog.product_variant WHERE id = ?",
                        BigDecimal.class, target.skuId())).isEqualByComparingTo(BigDecimal.ONE);
            }
        }
    }

    static CommercialReadinessLab readiness(ApplicationContext app, Target target, Map<Key, Binding> bindings,
                                                    Clock clock) {
        var jdbc = app.getBean(JdbcTemplate.class);
        return new CommercialReadinessLab(IDENTITY, app.getBean(CatalogReleaseHistory.class),
                ScopedPolicyAssessmentIT.availability(app, Set.of(target)), new PostgresCommercialReadiness(jdbc),
                new PostgresPublicationFeedback(jdbc), app.getBean(PlatformTransactionManager.class),
                bindings, clock, Duration.ofMinutes(5));
    }
}
