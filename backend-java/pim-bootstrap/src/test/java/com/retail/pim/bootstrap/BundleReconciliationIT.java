package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.BundleReconciliationLab.Runner;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.application.services.BatchComponentCoordinator;
import com.retail.pim.catalog.application.services.BatchComponentCoordinator.State;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BundleReconciliationIT {
    private static final Actor LAB_STEWARD = new Actor("https://bundle-lab.example.invalid", "synthetic-compliance");

    @Test
    void reconcilesCommittedFactsAcrossBoundariesAndPreservesIndependentHolds() throws Exception {
        var scheduledFamily = UUID.randomUUID();
        var exactBoundaryFamily = UUID.randomUUID();
        var splitBoundaryFamily = UUID.randomUUID();
        var largeFamily = UUID.randomUUID();
        String familyScope = String.join(",", scheduledFamily.toString(), exactBoundaryFamily.toString(),
                splitBoundaryFamily.toString(), largeFamily.toString());
        try (var database = database();
             var app = database.startApplication(context -> TestPropertyValues.of("pim.recovery.bundle-lab=true",
                     "pim.recovery.fact-outbox=true", "pim.recovery.bundle-lab-families=" + familyScope).applyTo(context))) {
            var jdbc = app.getBean(JdbcTemplate.class);
            var worker = app.getBean(Runner.class);
            assertThatThrownBy(() -> worker.pollCommittedFacts(UUID.randomUUID()))
                    .isInstanceOf(IllegalArgumentException.class);
            var holds = app.getBean(ScopedHoldService.class);
            for (int size : List.of(249, 250, 251)) {
                var family = switch (size) {
                    case 249 -> scheduledFamily;
                    case 250 -> exactBoundaryFamily;
                    default -> splitBoundaryFamily;
                };
                var scope = fixture(jdbc, size, family);
                place(holds, scope);
                if (size == 249) {
                    long started = System.nanoTime();
                    worker.reconcileConfiguredFamilies();
                    System.out.printf("BND001 scheduled_parents=249 poll_ms=%.2f%n",
                            (System.nanoTime() - started) / 1_000_000.0);
                    assertThat(drain(worker, scope.familyId())).isEmpty();
                } else {
                    assertThat(drain(worker, scope.familyId())).containsExactlyElementsOf(size == 250
                            ? List.of(250) : List.of(250, 1));
                }
                assertThat(blockers(jdbc, scope)).isEqualTo(size);
            }

            var scope = fixture(jdbc, 1200, largeFamily);
            var target = jdbc.queryForObject("""
                    SELECT parent.product_family_id, parent.id FROM catalog.product_variant parent
                    JOIN catalog.bundle_component relation ON relation.bundle_variant_id = parent.id
                    WHERE relation.component_sku = ? ORDER BY parent.id LIMIT 1
                    """, (row, index) -> new RecoverySkuAvailability.Target(
                            row.getObject(1, UUID.class), row.getObject(2, UUID.class)), scope.skuId().toString());
            var direct = new Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE");
            var directHold = place(holds, direct);
            var first = place(holds, scope);
            var familyHoldScope = new Scope(scope.familyId(), null, null, "VN", "ONLINE");
            var second = place(holds, familyHoldScope);
            holds.place(first.id(), scope, first.reason(), first.evidenceId(), LAB_STEWARD);
            // Emulate a temporarily missing earlier fact while the later fact is visible.
            jdbc.update("UPDATE catalog.recovery_fact_outbox SET sequence = 3 WHERE family_id = ? AND sequence = 1",
                    scope.familyId());
            assertThat(worker.pollCommittedFacts(scope.familyId()).state()).isEqualTo(State.GAP);
            assertThat(blockers(jdbc, scope)).isZero();
            jdbc.update("UPDATE catalog.recovery_fact_outbox SET sequence = 1 WHERE family_id = ? AND sequence = 3",
                    scope.familyId());

            var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
            tx.executeWithoutResult(outer -> {
                assertThat(worker.pollCommittedFacts(scope.familyId()).parents()).isEqualTo(250);
                outer.setRollbackOnly();
            });
            assertThat(blockers(jdbc, scope)).isEqualTo(250);
            var availability = ScopedPolicyAssessmentIT.availability(app, Set.of(target));
            assertThat(availability.check(target, "VN", "ONLINE")).isEqualTo(RecoverySkuAvailability.Eligibility.UNAVAILABLE);

            // New coordinator instance with the same durable checkpoint, after interruption.
            var restarted = new Runner(new BatchComponentCoordinator(
                    app.getBean(NamedParameterJdbcOperations.class),
                    app.getBean(ObjectMapper.class),
                    app.getBean(PlatformTransactionManager.class)), List.of(scope.familyId()));
            assertThat(drain(restarted, scope.familyId()))
                    .containsExactly(250, 250, 250, 200, 250, 250, 250, 250, 200);
            assertThat(blockers(jdbc, scope)).isEqualTo(2400);
            holds.clear(first.id(), scope, first.version(), UUID.randomUUID(), LAB_STEWARD);
            assertThat(drain(restarted, scope.familyId())).containsExactly(250, 250, 250, 250, 200);
            assertThat(blockers(jdbc, scope)).isEqualTo(1200);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.bundle_dependency_blocker WHERE origin_id = ?",
                    Long.class, first.id())).isZero();
            holds.clear(second.id(), familyHoldScope, second.version(), UUID.randomUUID(), LAB_STEWARD);
            assertThat(drain(restarted, scope.familyId())).containsExactly(250, 250, 250, 250, 200);
            assertThat(blockers(jdbc, scope)).isZero();
            assertThat(holds.restriction(direct)).isEqualTo(ScopedHoldService.Restriction.WITHHELD);
            assertThat(jdbc.queryForObject("""
                    SELECT version FROM compliance.scoped_hold WHERE hold_id = ? AND cleared_at IS NULL
                    """, Long.class, directHold.id())).isEqualTo(directHold.version());
            assertThat(availability.check(target, "VN", "ONLINE")).isEqualTo(RecoverySkuAvailability.Eligibility.UNAVAILABLE);
            assertThat(restarted.pollCommittedFacts(scope.familyId()).state()).isEqualTo(State.IDLE);
            tx.executeWithoutResult(status -> app.getBean(CatalogRecoveryFacts.class).retired(scope.familyId(), scope.skuId()));
            assertThat(drain(restarted, scope.familyId())).containsExactly(250, 250, 250, 250, 200);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM catalog.bundle_dependency_blocker
                    WHERE component_family_id = ? AND origin_kind = 'retirement' AND origin_id = ?
                    """, Long.class, scope.familyId(), scope.skuId())).isEqualTo(1200);
        }
    }

    @Test
    void postgresLocksFamiliesInOrderAndRetryPreservesCatalogUpdate() throws Exception {
        var componentFamily = UUID.randomUUID();
        try (var database = database();
             var app = database.startApplication(context -> TestPropertyValues.of("pim.recovery.bundle-lab=true",
                     "pim.recovery.fact-outbox=true", "pim.recovery.bundle-lab-families=" + componentFamily).applyTo(context));
             var middleConnection = database.dataSource().getConnection();
             var probeConnection = database.dataSource().getConnection()) {
            var jdbc = app.getBean(JdbcTemplate.class);
            var worker = app.getBean(Runner.class);
            var scope = fixture(jdbc, 3, componentFamily);
            place(app.getBean(ScopedHoldService.class), scope);
            var families = jdbc.queryForList("""
                    SELECT parent.product_family_id FROM catalog.product_variant parent
                    JOIN catalog.bundle_component relation ON relation.bundle_variant_id = parent.id
                    WHERE relation.component_sku = ? ORDER BY parent.product_family_id
                    """, UUID.class, scope.skuId().toString());
            var middle = new JdbcTemplate(new SingleConnectionDataSource(middleConnection, true));
            var probe = new JdbcTemplate(new SingleConnectionDataSource(probeConnection, true));
            middleConnection.setAutoCommit(false);
            int middlePid = middle.queryForObject("SELECT pg_backend_pid()", Integer.class);
            middle.queryForObject("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE", UUID.class, families.get(1));

            var repository = app.getBean(ProductRepository.class);
            var product = repository.findById(families.get(2)).orElseThrow();
            var sku = product.getVariants().get(0);
            long originalVersion = product.getVersion();
            sku.setName("Concurrent synthetic Catalog edit");
            long version;
            var executor = Executors.newSingleThreadExecutor();
            try {
                long start = System.nanoTime();
                var stalled = executor.submit(() -> worker.pollCommittedFacts(scope.familyId()));
                boolean waiting = false;
                for (int attempt = 0; attempt < 100 && !waiting; attempt++) {
                    waiting = Boolean.TRUE.equals(jdbc.queryForObject("""
                            SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                            WHERE ? = ANY(pg_blocking_pids(pid)))
                            """, Boolean.class, middlePid));
                    if (!waiting) {
                        Thread.sleep(20);
                    }
                }
                assertThat(waiting).isTrue();
                assertThatThrownBy(() -> probe.queryForObject("""
                        SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE NOWAIT
                        """, UUID.class, families.get(0))).hasRootCauseInstanceOf(java.sql.SQLException.class)
                        .satisfies(failure -> assertThat(((java.sql.SQLException) failure.getCause()).getSQLState())
                                .isEqualTo("55P03"));
                long lockObserved = System.nanoTime();
                assertThat(probe.queryForObject("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE NOWAIT",
                        UUID.class, families.get(2))).isEqualTo(families.get(2));
                version = repository.save(product).getVersion();
                assertThat(version).isGreaterThan(originalVersion);
                assertThatThrownBy(() -> stalled.get(8, TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasRootCauseInstanceOf(java.sql.SQLException.class);
                long completed = System.nanoTime();
                assertThat(probe.queryForObject("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE NOWAIT",
                        UUID.class, families.get(0))).isEqualTo(families.get(0));
                System.out.printf("BND001 contention_timeout_ms=%.2f observed_lock_window_ms=%.2f%n",
                        (completed - start) / 1_000_000.0, (completed - lockObserved) / 1_000_000.0);
                assertThat(blockers(jdbc, scope)).isZero();
            } finally {
                middleConnection.rollback();
                executor.shutdownNow();
            }
            assertThat(drain(worker, scope.familyId())).containsExactly(3);
            var persisted = repository.findById(product.getId()).orElseThrow();
            assertThat(persisted.getVersion()).isEqualTo(version);
            assertThat(persisted.getVariantBySku(sku.getSku()).getName()).isEqualTo("Concurrent synthetic Catalog edit");
            assertThat(blockers(jdbc, scope)).isEqualTo(3);
        }
    }

    private static PostgresTestDatabase database() throws Exception {
        var database = PostgresTestDatabase.create();
        database.installSchema();
        for (var script : List.of("06-scoped-compliance-holds.sql", "21-catalog-recovery-outbox.sql",
                "23-syndication-recovery-inbox.sql", "26-catalog-bundle-reconciliation.sql")) {
            database.applyScript(script);
        }
        return database;
    }

    private static Scope fixture(JdbcTemplate jdbc, int size, UUID componentFamily) {
        var component = UUID.randomUUID();
        jdbc.update("INSERT INTO catalog.product_family (id, code, name) VALUES (?, ?, 'Synthetic component')",
                componentFamily, componentFamily.toString());
        jdbc.update("""
                INSERT INTO catalog.product_variant (id, product_family_id, sku, name, price)
                VALUES (?, ?, ?, 'Synthetic component', 1)
                """, component, componentFamily, component.toString());
        jdbc.update("""
                WITH families AS (
                    INSERT INTO catalog.product_family (code, name)
                    SELECT gen_random_uuid()::text, 'Synthetic bundle' FROM generate_series(1, ?)
                    RETURNING id, code
                ), variants AS (
                    INSERT INTO catalog.product_variant (product_family_id, sku, name, price)
                    SELECT id, code, 'Synthetic bundle', 1 FROM families RETURNING id
                )
                INSERT INTO catalog.bundle_component (bundle_variant_id, component_sku, required_qty)
                SELECT id, ?, 1 FROM variants
                """, size, component.toString());
        return new Scope(componentFamily, component, null, "VN", "ONLINE");
    }

    private static ScopedHold place(ScopedHoldService holds, Scope scope) {
        return holds.place(UUID.randomUUID(), scope, "SYNTHETIC_TEST", UUID.randomUUID(), LAB_STEWARD);
    }

    private static long blockers(JdbcTemplate jdbc, Scope scope) {
        return jdbc.queryForObject("SELECT count(*) FROM catalog.bundle_dependency_blocker WHERE component_family_id = ?",
                Long.class, scope.familyId());
    }

    private static List<Integer> drain(Runner worker, UUID family) {
        var sizes = new ArrayList<Integer>();
        while (sizes.size() < 15) {
            long start = System.nanoTime();
            var result = worker.pollCommittedFacts(family);
            if (result.state() == State.IDLE) {
                return sizes;
            }
            assertThat(result.state()).isEqualTo(State.APPLIED);
            sizes.add(result.parents());
            System.out.printf("BND001 sequence=%d parents=%d transaction_ms=%.2f%n",
                    result.sequence(), result.parents(), (System.nanoTime() - start) / 1_000_000.0);
        }
        throw new AssertionError("Reconciliation did not drain within the expected batch count");
    }
}
