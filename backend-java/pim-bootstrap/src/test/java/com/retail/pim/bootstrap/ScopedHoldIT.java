package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimHoldCommands;
import com.retail.pim.bootstrap.security.PimHoldCommands.Evidence;
import com.retail.pim.bootstrap.security.PimHoldCommands.Grant;
import com.retail.pim.bootstrap.security.PimHoldCommands.Operation;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.commands.PublishProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.application.services.ScopedHoldService.Restriction;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import com.retail.pim.shared.exceptions.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopedHoldIT {
    private static final String ISSUER = "https://issuer.example.invalid";
    private static final Actor PLACER = new Actor(ISSUER, "placer");
    private static final Actor CLEARER = new Actor(ISSUER, "clearer");
    private static final PimJwtIdentity IDENTITY =
            new PimJwtIdentity(ISSUER, "pim", Map.of("staff", ActorType.HUMAN, "machine", ActorType.MACHINE));

    @Test
    void clearsOnlyTheMatchingHoldAndRetainsBothDecisionsOnRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            install(database);
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            UUID placement = UUID.randomUUID();
            UUID clearance = UUID.randomUUID();
            UUID familyId;
            UUID sku;
            try (var app = database.startApplication()) {
                var repository = app.getBean(ProductRepository.class);
                var seeded = seed(repository);
                familyId = seeded.getId();
                sku = seeded.getVariantBySku("HOLD-TEST-SKU").getId();
                var lot = new Scope(familyId, sku, "LOT-1", "VN", "ONLINE");
                var family = new Scope(familyId, null, null, "VN", "ONLINE");
                var service = app.getBean(ScopedHoldService.class);
                var commands = new PimHoldCommands(IDENTITY, app.getBean(PimCommandFailures.class), service, Set.of(
                        new Grant(PLACER, lot, Operation.PLACE), new Grant(PLACER, family, Operation.PLACE),
                        new Grant(CLEARER, lot, Operation.CLEAR)), Set.of(
                        new Evidence(placement, first, lot, Operation.PLACE),
                        new Evidence(placement, second, family, Operation.PLACE),
                        new Evidence(clearance, first, lot, Operation.CLEAR)));
                var placer = actor("staff", "placer");
                var clearer = actor("staff", "clearer");
                assertThat(service.restriction(lot)).isEqualTo(Restriction.RECHECK_REQUIRED);
                var placed = commands.place(placer, first, lot, "SAFETY", placement);
                assertThat(commands.place(placer, first, lot, "SAFETY", placement)).isEqualTo(placed);
                assertThatThrownBy(() -> commands.place(placer, first, lot, "DIFFERENT", placement))
                        .isInstanceOf(DomainException.class);
                assertThat(service.restriction(new Scope(familyId, sku, null, "vn", "online")))
                        .isEqualTo(Restriction.WITHHELD);
                // No trusted lot-to-inventory map is available in the lab.
                assertThat(service.restriction(new Scope(familyId, sku, "LOT-2", "VN", "ONLINE")))
                        .isEqualTo(Restriction.WITHHELD);
                commands.place(placer, second, family, "SAFETY", placement);
                assertThat(service.restriction(new Scope(familyId, sku, "LOT-1", "EU", "ONLINE")))
                        .isEqualTo(Restriction.RECHECK_REQUIRED);
                assertThatThrownBy(() -> commands.clear(placer, first, lot, 1, clearance))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.clear(actor("machine", "clearer"), first, lot, 1, clearance))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.clear(clearer, second, lot, 1, clearance))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.clear(clearer, first, lot, 0, clearance))
                        .isInstanceOf(DomainException.class).hasMessageContaining("version");
                var cleared = commands.clear(clearer, first, lot, 1, clearance);
                CommandFailureAssertions.assertRecorded(app, "HOLD_PLACE", "HOLD_CLEAR");
                assertThat(cleared.version()).isEqualTo(2);
                assertThat(cleared.cleared()).isTrue();
                assertThat(commands.clear(clearer, first, lot, 1, clearance)).isEqualTo(cleared);
                assertThat(service.restriction(lot)).isEqualTo(Restriction.WITHHELD);
                assertThat(service.restriction(new Scope(familyId, UUID.randomUUID(), null, null, null)))
                        .isEqualTo(Restriction.WITHHELD);

                var legacy = repository.findById(familyId).orElseThrow();
                legacy.applyHold("LEGACY-REASON");
                repository.save(legacy);
            }
            try (var app = database.startApplication()) {
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForMap("""
                        SELECT placed_subject, cleared_subject, placement_evidence, clearance_evidence, version
                        FROM compliance.scoped_hold WHERE hold_id = ?
                        """, first)).containsEntry("placed_subject", "placer").containsEntry("cleared_subject", "clearer")
                        .containsEntry("placement_evidence", placement).containsEntry("clearance_evidence", clearance)
                        .containsEntry("version", 2L);
                assertThat(jdbc.queryForObject("SELECT version FROM compliance.scoped_hold WHERE hold_id = ?",
                        Long.class, second)).isEqualTo(1L);
                var service = app.getBean(ScopedHoldService.class);
                assertThat(service.restriction(new Scope(familyId, sku, null, "EU", "STORE")))
                        .isEqualTo(Restriction.WITHHELD);
            }
        }
    }

    @Test
    void competingClearancesRecordOneWinnerAndRollbackLeavesNoHold() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            install(database);
            try (var app = database.startApplication()) {
                var seeded = seed(app.getBean(ProductRepository.class));
                var scope = new Scope(seeded.getId(), null, null, "VN", "ONLINE");
                var service = app.getBean(ScopedHoldService.class);
                UUID rolledBack = UUID.randomUUID();
                new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
                    service.place(rolledBack, scope, "ROLLBACK", UUID.randomUUID(), PLACER);
                    tx.setRollbackOnly();
                });
                assertThat(service.restriction(scope)).isEqualTo(Restriction.RECHECK_REQUIRED);

                UUID id = UUID.randomUUID();
                service.place(id, scope, "SAFETY", UUID.randomUUID(), PLACER);
                UUID evidenceA = UUID.randomUUID();
                UUID evidenceB = UUID.randomUUID();
                var commands = new PimHoldCommands(IDENTITY, app.getBean(PimCommandFailures.class), service,
                        Set.of(new Grant(CLEARER, scope, Operation.CLEAR)),
                        Set.of(new Evidence(evidenceA, id, scope, Operation.CLEAR),
                                new Evidence(evidenceB, id, scope, Operation.CLEAR)));
                var pool = Executors.newFixedThreadPool(2);
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try {
                    var first = pool.submit(() -> tryClear(commands, id, scope, evidenceA, ready, start));
                    var second = pool.submit(() -> tryClear(commands, id, scope, evidenceB, ready, start));
                    assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                    start.countDown();
                    assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                            .containsExactlyInAnyOrder(true, false);
                } finally {
                    pool.shutdownNow();
                }
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM compliance.scoped_hold", Long.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT clearance_evidence FROM compliance.scoped_hold WHERE hold_id = ?",
                        UUID.class, id)).isIn(evidenceA, evidenceB);
                assertThat(service.restriction(scope)).isEqualTo(Restriction.RECHECK_REQUIRED);
            }
        }
    }

    @Test
    void ordersActualPublicationAndHoldPlacementOnTheSameFamily() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            install(database);
            try (var app = database.startApplication(context ->
                    TestPropertyValues.of("pim.recovery.scoped-holds=true").applyTo(context))) {
                var lifecycle = app.getBean(ProductLifecycleService.class);
                var holds = app.getBean(ScopedHoldService.class);
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));

                UUID first = approvedFamily(lifecycle, "HOLD-FIRST");
                var firstScope = new Scope(first, null, null, "VN", "ONLINE");
                var firstCommand = new PublishProductCommand(first, "VN", "ONLINE", "fixture-publisher");
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var readyToPublish = new CountDownLatch(1);
                    var releaseAfterHold = tx.execute(status -> {
                        holds.place(UUID.randomUUID(), firstScope, "SAFETY", UUID.randomUUID(), PLACER);
                        var competing = executor.submit(() -> {
                            readyToPublish.countDown();
                            return lifecycle.publishProduct(firstCommand);
                        });
                        assertBlocked(readyToPublish, competing);
                        return competing;
                    });
                    assertThatThrownBy(() -> releaseAfterHold.get(10, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(DomainException.class);
                    assertThat(lifecycle.getProductById(first).getPublishedSnapshot()).isNull();

                    UUID second = approvedFamily(lifecycle, "RELEASE-FIRST");
                    var secondScope = new Scope(second, null, null, "VN", "ONLINE");
                    var secondCommand = new PublishProductCommand(second, "VN", "ONLINE", "fixture-publisher");
                    var readyToPlace = new CountDownLatch(1);
                    var holdAfterRelease = tx.execute(status -> {
                        assertThat(lifecycle.publishProduct(secondCommand).getStatus())
                                .isEqualTo(ProductLifecycleState.PUBLISHED);
                        var competing = executor.submit(() -> {
                            readyToPlace.countDown();
                            return holds.place(UUID.randomUUID(), secondScope, "SAFETY", UUID.randomUUID(), PLACER);
                        });
                        assertBlocked(readyToPlace, competing);
                        return competing;
                    });
                    assertThat(holdAfterRelease.get(10, TimeUnit.SECONDS).version()).isEqualTo(1);
                    assertThat(lifecycle.getProductById(second).getPublishedSnapshot()).isNotEmpty();
                    assertThat(holds.restriction(secondScope)).isEqualTo(Restriction.WITHHELD);
                } finally {
                    executor.shutdownNow();
                }
            }
        }
    }

    private static void assertBlocked(CountDownLatch ready, java.util.concurrent.Future<?> command) {
        assertThatCode(() -> assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue()).doesNotThrowAnyException();
        assertThatThrownBy(() -> command.get(250, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
    }

    private static UUID approvedFamily(ProductLifecycleService lifecycle, String code) {
        UUID id = lifecycle.createDraftProduct(new CreateDraftProductCommand(
                code, "Fixture family", null, null, Map.of(), null)).getId();
        var dimensions = new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm");
        lifecycle.addVariant(id, new Variant(UUID.randomUUID(), code + "-SKU", "Fixture SKU", BigDecimal.ONE,
                "USD", dimensions, Map.of(), List.of(DigitalAsset.primaryImage("https://example.invalid/fixture.png")), true));
        lifecycle.enrichProduct(id, Map.of("en", "Fixture description"), Map.of(
                "description_quality", AttributeValue.ofString("HIGH")));
        lifecycle.approveProduct(id);
        return id;
    }

    private static boolean tryClear(PimHoldCommands commands, UUID id, Scope scope, UUID evidence,
                                    CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("Clearance race did not start");
        }
        try {
            commands.clear(actor("staff", "clearer"), id, scope, 1, evidence);
            return true;
        } catch (DomainException conflict) {
            assertThat(conflict).hasMessageContaining("version");
            return false;
        }
    }

    private static void install(PostgresTestDatabase database) throws Exception {
        database.installSchema();
        database.applyScript("06-scoped-compliance-holds.sql");
    }

    private static ProductFamily seed(ProductRepository repository) {
        var family = ProductFamily.createDraft("HOLD-TEST", "Hold fixture", null, null, Map.of());
        family.addVariant(new Variant(UUID.randomUUID(), "HOLD-TEST-SKU", "Hold fixture SKU", BigDecimal.ONE,
                "USD", null, Map.of(), List.of(), true));
        return repository.save(family);
    }

    private static JwtAuthenticationToken actor(String client, String subject) {
        var jwt = Jwt.withTokenValue("fixture").header("alg", "RS256").issuer(ISSUER).subject(subject)
                .claim("azp", client).build();
        return (JwtAuthenticationToken) IDENTITY.authenticationConverter().convert(jwt);
    }
}
