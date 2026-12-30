package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.ScheduledPublicationLab;
import com.retail.pim.bootstrap.workers.PublicationWithdrawalLab;
import com.retail.pim.catalog.application.facades.CatalogHoldTargetFacts;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository;
import com.retail.pim.syndication.infrastructure.database.PostgresWithdrawal;
import com.retail.pim.bootstrap.workers.CommercialReadinessLab;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule.Plan;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule.State;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import static com.retail.pim.bootstrap.ChannelPublicationLabIT.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledPublicationLabIT {
    @Test
    void recoversDurableSchedulesAndKeepsTransportOutsideIngestion() throws Exception {
        var timestamp = new AtomicReference<>(Instant.parse("2026-12-02T00:00:00Z"));
        var clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(instant(), zone); }
            @Override public Instant instant() { return timestamp.get(); }
        };
        var source = new SyntheticCommercialProvider(clock);
        var producer = machine("synthetic-erp-oms");
        var orchard = new Key("synthetic-erp-oms", ORCHARD, "OUTBOUND-1");
        var harbor = new Key("synthetic-erp-oms", HARBOR, "OUTBOUND-1");
        var evidence = UUID.randomUUID();
        var orchardRemote = new SyntheticPublicationDestination(evidence, clock);
        var harborRemote = new SyntheticPublicationDestination(evidence, clock);
        harborRemote.outcome = Outcome.REJECTED;
        var transport = Executors.newFixedThreadPool(2);
        var worker = Executors.newSingleThreadExecutor();
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (var script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "28-syndication-publication-feedback.sql",
                    "29-syndication-commercial-readiness.sql", "30-syndication-publication-schedule.sql",
                    "31-syndication-withdrawal.sql")) {
                database.applyScript(script);
            }
            Target target;
            Plan first;
            Plan rejected;
            Plan obsolete;
            Plan pendingHold;
            UUID withdrawn;
            UUID declined;
            UUID earlier;
            UUID pendingWithdrawal;
            try (var app = start(database)) {
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("DELIVERY-LAB", "Synthetic delivery", "")).getId();
                app.getBean(CategorySchemaService.class).publish(category, 0,
                        Map.of("approved", new Definition(Type.BOOLEAN, null, true, null, Set.of())));
                app.getBean(ComplianceRuleRepository.class).save(new ComplianceRule("DELIVERY-LAB", "Lab approval",
                        null, 20, RuleSeverity.BLOCKING, RuleScope.of(List.of("DELIVERY-LAB"), List.of("VN"),
                        List.of("ONLINE")), "{\"==\":[{\"var\":\"approved\"},true]}", "Approval required", true));
                var catalog = app.getBean(ProductLifecycleService.class);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand("DELIVERY", "Synthetic delivery",
                        "", category, FIELDS, null));
                target = new Target(family.getId(), UUID.randomUUID());
                catalog.addVariant(family.getId(), new Variant(target.skuId(), "DELIVERY-SKU", "Synthetic SKU",
                        BigDecimal.ONE, "USD", new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                        BigDecimal.ONE, "cm"), FIELDS, List.of(DigitalAsset.primaryImage("https://example.invalid/item.png")), true));
                var release = publish(app, catalog, target, 1);
                var store = store(app);
                var readiness = CommercialReadinessLabIT.readiness(app, target,
                        bindings(target, producer, orchard, harbor), clock);
                var delivery = assembly(app, target, evidence, store, readiness, orchardRemote, harborRemote, clock, transport);
                source.update(orchard, BigDecimal.TEN, "USD", 0);
                source.send(readiness, token(producer), orchard);
                source.update(harbor, BigDecimal.TEN, "USD", 3);
                source.send(readiness, token(producer), harbor);
                first = plan(orchard, target, release, OffsetDateTime.now(clock).plusSeconds(310));
                rejected = plan(harbor, target, release, OffsetDateTime.now(clock).plusSeconds(330));
                obsolete = plan(orchard, target, release, OffsetDateTime.now(clock).plusSeconds(350));
                delivery.schedule(first);
                delivery.schedule(first);
                delivery.schedule(rejected);
                delivery.schedule(obsolete);
                assertThat(delivery.visible(first.request())).isFalse();
                assertThat(delivery.poll()).isFalse();
            }
            try (var app = start(database)) {
                var store = store(app);
                var readiness = CommercialReadinessLabIT.readiness(app, target,
                        bindings(target, producer, orchard, harbor), clock);
                var delivery = assembly(app, target, evidence, store, readiness, orchardRemote, harborRemote, clock, transport);
                assertThat(delivery.poll()).isFalse();
                timestamp.updateAndGet(now -> now.plusSeconds(310));
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(first.request()).orElseThrow().state()).isEqualTo(State.WITHHELD);
                assertThat(orchardRemote.effects()).isZero();
                source.update(orchard, BigDecimal.TEN, "USD", 0);
                source.send(readiness, token(producer), orchard);
                timestamp.updateAndGet(now -> now.plusSeconds(1));

                var reached = new CountDownLatch(1);
                var releaseResponse = new CountDownLatch(1);
                orchardRemote.afterEffect = () -> {
                    reached.countDown();
                    try {
                        releaseResponse.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                };
                var inFlight = worker.submit(delivery::poll);
                try {
                    assertThat(reached.await(2, TimeUnit.SECONDS)).isTrue();
                    assertThat(delivery.poll()).isFalse();
                    assertThat(delivery.visible(first.request())).isFalse();
                    source.update(harbor, BigDecimal.TEN, "USD", 2);
                    assertThat(source.send(readiness, token(producer), harbor)).isEqualTo(Receipt.RECORDED);
                    // Let the worker's transport deadline pass after the independent destination accepted.
                    assertThat(inFlight.get(4, TimeUnit.SECONDS)).isTrue();
                    assertThat(store.find(first.request()).orElseThrow().state()).isEqualTo(State.UNCERTAIN);
                } finally {
                    releaseResponse.countDown();
                }
                assertThat(orchardRemote.effects()).isEqualTo(1);
            }
            try (var app = start(database)) {
                var store = store(app);
                var readiness = CommercialReadinessLabIT.readiness(app, target,
                        bindings(target, producer, orchard, harbor), clock);
                var delivery = assembly(app, target, evidence, store, readiness, orchardRemote, harborRemote, clock, transport);
                timestamp.updateAndGet(now -> now.plusSeconds(2));
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(first.request()).orElseThrow().state()).isEqualTo(State.ACKNOWLEDGED);
                assertThat(delivery.visible(first.request())).isTrue();
                assertThat(orchardRemote.effects()).isEqualTo(1);

                timestamp.set(rejected.embargo().toInstant());
                harborRemote.offline = true;
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(rejected.request()).orElseThrow().state()).isEqualTo(State.RETRYING);
                harborRemote.offline = false;
                timestamp.updateAndGet(now -> now.plusSeconds(1));
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(rejected.request()).orElseThrow().state()).isEqualTo(State.FAILED);
                assertThat(harborRemote.effects()).isEqualTo(1);
                assertThat(delivery.visible(rejected.request())).isFalse();

                var v2 = publish(app, app.getBean(ProductLifecycleService.class), target, 2);
                timestamp.set(obsolete.embargo().toInstant());
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(obsolete.request()).orElseThrow().state()).isEqualTo(State.SUPERSEDED);
                assertThat(delivery.visible(first.request())).isFalse();

                var crash = plan(orchard, target, v2, OffsetDateTime.now(clock));
                delivery.schedule(crash);
                var claimed = store.claim(OffsetDateTime.now(clock)).orElseThrow();
                assertThat(store.beginSend(claimed, OffsetDateTime.now(clock))).isTrue();
                var channel = ChannelPublicationLabIT.assembly(app, target, evidence);
                var attempt = channel.submit(token(SENDER), ORCHARD, target, v2.id(), v2.version(), crash.request());
                orchardRemote.send(attempt);
                harborRemote.outcome = Outcome.ACCEPTED;
                var harborAttempt = channel.submit(token(SENDER), HARBOR, target, v2.id(), v2.version(), UUID.randomUUID());
                channel.receive(token(HARBOR_REPORTER), HARBOR, harborRemote.send(harborAttempt));
                var hold = app.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE"),
                        "Synthetic hold following independent effect", UUID.randomUUID(),
                        new ScopedHold.Actor("synthetic", "steward"));
                var withdrawals = withdrawals(app, orchardRemote, harborRemote, clock, transport);
                var operator = token(machine("synthetic-withdrawal"));
                assertThatThrownBy(() -> withdrawals.request(operator, ORCHARD, crash.request(), hold.id(), hold.version() + 1))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> withdrawals.request(token(READER), ORCHARD, crash.request(), hold.id(), hold.version()))
                        .isInstanceOf(AccessDeniedException.class);
                earlier = withdrawals.request(operator, ORCHARD, first.request(), hold.id(), hold.version());
                orchardRemote.lookupDelayMs = 2500;
                assertThat(withdrawals.poll()).isTrue();
                orchardRemote.lookupDelayMs = 0;
                assertThat(withdrawalState(app, earlier)).isEqualTo("UNKNOWN");
                assertThat(orchardRemote.lookup(attempt)).isPresent();
                withdrawn = withdrawals.request(operator, ORCHARD, crash.request(), hold.id(), hold.version());
                assertThat(withdrawals.request(operator, ORCHARD, crash.request(), hold.id(), hold.version())).isEqualTo(withdrawn);
                orchardRemote.loseWithdrawalResponse = true;
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawalState(app, withdrawn)).isEqualTo("UNKNOWN");
                assertThat(orchardRemote.lookup(attempt)).isEmpty();
                declined = withdrawals.request(operator, HARBOR, harborAttempt.requestId(), hold.id(), hold.version());
                harborRemote.rejectWithdrawal = true;
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawalState(app, declined)).isEqualTo("REJECTED");
                assertThat(harborRemote.lookup(harborAttempt)).isPresent();
                var independentHold = app.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE"),
                        "Independent synthetic hold", UUID.randomUUID(), new ScopedHold.Actor("synthetic", "steward"));
                pendingWithdrawal = withdrawals.request(operator, HARBOR, harborAttempt.requestId(),
                        independentHold.id(), independentHold.version());
                harborRemote.rejectWithdrawal = false;
                harborRemote.pendingWithdrawal = true;
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawalState(app, pendingWithdrawal)).isEqualTo("PENDING");
                assertThat(harborRemote.lookup(harborAttempt)).isPresent();
                harborRemote.pendingWithdrawal = false;
                assertThat(delivery.poll()).isFalse();
                timestamp.updateAndGet(now -> now.plusSeconds(15));
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(crash.request()).orElseThrow().state()).isEqualTo(State.ACKNOWLEDGED);
                assertThat(orchardRemote.effects()).isEqualTo(2);
                assertThat(channel.receive(token(ORCHARD_REPORTER), ORCHARD,
                        orchardRemote.lookup(crash.request()).orElseThrow()))
                        .isEqualTo(PostgresPublicationFeedback.Result.DUPLICATE);

                pendingHold = plan(harbor, target, v2, OffsetDateTime.now(clock));
                delivery.schedule(pendingHold);
                assertThat(delivery.visible(crash.request())).isFalse();
                assertThat(delivery.poll()).isTrue();
                assertThat(store.find(pendingHold.request()).orElseThrow().state()).isEqualTo(State.WITHHELD);
                assertThat(harborRemote.effects()).isEqualTo(2);
                assertThat(orchardRemote.lookup(crash.request())).isPresent();
            }
            try (var app = start(database)) {
                var withdrawals = withdrawals(app, orchardRemote, harborRemote, clock, transport);
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawals.poll()).isTrue();
                assertThat(withdrawalState(app, pendingWithdrawal)).isEqualTo("CONFIRMED");
                assertThat(withdrawalState(app, withdrawn)).isEqualTo("CONFIRMED");
                assertThat(withdrawalState(app, declined)).isEqualTo("REJECTED");
                assertThat(withdrawalState(app, earlier)).isEqualTo("RETRYING");
                assertThat(withdrawals.poll()).isFalse();
            }
        } finally {
            worker.shutdownNow();
            transport.shutdownNow();
        }
    }

    private static PublicationWithdrawalLab withdrawals(ApplicationContext app, SyntheticPublicationDestination orchard,
                                                         SyntheticPublicationDestination harbor, Clock clock,
                                                         java.util.concurrent.ExecutorService transport) {
        var jdbc = app.getBean(JdbcTemplate.class);
        var operator = machine("synthetic-withdrawal");
        return new PublicationWithdrawalLab(IDENTITY, app.getBean(CatalogHoldTargetFacts.class),
                app.getBean(ScopedHoldRepository.class), new PostgresPublicationFeedback(jdbc), new PostgresWithdrawal(jdbc),
                app.getBean(PlatformTransactionManager.class), Map.of(ORCHARD, new PublicationWithdrawalLab.Route(operator, orchard),
                HARBOR, new PublicationWithdrawalLab.Route(operator, harbor)), clock, transport);
    }

    private static String withdrawalState(ApplicationContext app, UUID withdrawal) {
        return app.getBean(JdbcTemplate.class).queryForObject(
                "SELECT state FROM syndication.publication_withdrawal WHERE id = ?", String.class, withdrawal);
    }

    private static org.springframework.context.ConfigurableApplicationContext start(PostgresTestDatabase database) {
        return database.startApplication(ctx -> TestPropertyValues.of("pim.recovery.scoped-policy=true",
                "pim.recovery.scoped-holds=true", "pim.recovery.fact-outbox=true").applyTo(ctx));
    }

    private static Map<Key, Binding> bindings(Target target, com.retail.pim.bootstrap.security.PimJwtIdentity.Actor producer,
                                               Key orchard, Key harbor) {
        var binding = new Binding(target, "USD", producer, READER);
        return Map.of(orchard, binding, harbor, binding);
    }

    private static PostgresPublicationSchedule store(ApplicationContext app) {
        return new PostgresPublicationSchedule(app.getBean(JdbcTemplate.class), app.getBean(PlatformTransactionManager.class));
    }

    private static Plan plan(Key key, Target target, CatalogReleaseHistory.Release release, OffsetDateTime time) {
        return new Plan(UUID.randomUUID(), key, target.familyId(), target.skuId(), release.id(), release.version(),
                time, "PUBLISH");
    }

    private static ScheduledPublicationLab assembly(ApplicationContext app, Target target, UUID evidence,
                                                    PostgresPublicationSchedule store, CommercialReadinessLab readiness,
                                                    SyntheticPublicationDestination orchard,
                                                    SyntheticPublicationDestination harbor, Clock clock,
                                                    java.util.concurrent.ExecutorService transport) {
        return new ScheduledPublicationLab(store, readiness, ChannelPublicationLabIT.assembly(app, target, evidence), Map.of(
                ORCHARD, new ScheduledPublicationLab.Route(orchard, token(ORCHARD_REPORTER)),
                HARBOR, new ScheduledPublicationLab.Route(harbor, token(HARBOR_REPORTER))),
                token(READER), token(SENDER), clock, transport);
    }
}
