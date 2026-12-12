package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.services.FamilyHoldManagementService;
import com.retail.pim.catalog.application.services.VariantStateManagementService;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/** Selected explicitly with -Dit.test=CatalogWriteRaceProbe. Outcomes are observations for REC-DATA-005. */
class CatalogWriteRaceProbe {

    private enum Scenario { SAME_SKU, DISJOINT_SKUS, FAMILY_HOLD_AND_SKU, TWO_FAMILY_HOLDS }

    @ParameterizedTest
    @EnumSource(Scenario.class)
    void writesFromTwoSnapshots(Scenario scenario) throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var lab = new Lab(application);
                UUID id = lab.seed("RACE", 2);
                var baseline = lab.observe(id);
                var secondLoaded = new CountDownLatch(1);
                var firstCommitted = new CountDownLatch(1);
                var secondPid = new AtomicInteger();
                var staleReread = new AtomicReference<Observation>();
                var sqlReread = new AtomicReference<String>();
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var second = executor.submit(() -> lab.attempt(id, stale -> {
                        secondPid.set(lab.backendPid());
                        assertThat(Observation.of(stale)).isEqualTo(baseline);
                        secondLoaded.countDown();
                        await(firstCommitted);
                        staleReread.set(lab.observe(id));
                        sqlReread.set(lab.jdbc.queryForObject("""
                                SELECT pf.version || '/' || v.name FROM catalog.product_family pf
                                JOIN catalog.product_variant v ON v.product_family_id = pf.id
                                WHERE pf.id = ? AND v.sku = 'RACE-0'
                                """, String.class, id));
                        if (scenario == Scenario.TWO_FAMILY_HOLDS) {
                            stale.applyHold("HOLD-B");
                        } else {
                            String sku = scenario == Scenario.DISJOINT_SKUS ? "RACE-1" : "RACE-0";
                            stale.getVariantBySku(sku).applyChannelStatus("WEB", "HIDDEN");
                        }
                    }));
                    await(secondLoaded);
                    var firstPid = new AtomicInteger();
                    if (scenario == Scenario.FAMILY_HOLD_AND_SKU || scenario == Scenario.TWO_FAMILY_HOLDS) {
                        lab.transactions.executeWithoutResult(status -> {
                            firstPid.set(lab.backendPid());
                            application.getBean(FamilyHoldManagementService.class).applyHold(id, "HOLD-A", baseline.version());
                            lab.flush();
                        });
                    } else {
                        assertThat(lab.attempt(id, family -> {
                            firstPid.set(lab.backendPid());
                            family.getVariantBySku("RACE-0").setName("First writer");
                        }).boundary()).isEqualTo("committed");
                    }
                    assertThat(firstPid.get()).isNotEqualTo(secondPid.get());
                    var afterFirst = lab.observe(id);
                    firstCommitted.countDown();
                    var outcome = second.get(20, TimeUnit.SECONDS);
                    assertThat(staleReread.get()).isNotNull();
                    var result = lab.observe(id);
                    System.out.printf("RACE %s pids=%d/%d baseline=%s afterFirst=%s sameContext=%s sqlRead=%s second=%s final=%s%n",
                            scenario, firstPid.get(), secondPid.get(), baseline, afterFirst, staleReread.get(), sqlReread.get(),
                            outcome, result);
                } finally {
                    firstCommitted.countDown();
                    executor.shutdownNow();
                    assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
                }
            }
        }
    }

    @Test
    void capturesOverlappingChildRowLock() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var lab = new Lab(application);
                UUID id = lab.seed("RACE", 2);
                var secondLoaded = new CountDownLatch(1);
                var firstFlushed = new CountDownLatch(1);
                var secondPid = new AtomicInteger();
                var firstPid = new AtomicInteger();
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var second = executor.submit(() -> lab.attempt(id, stale -> {
                        secondPid.set(lab.backendPid());
                        secondLoaded.countDown();
                        await(firstFlushed);
                        stale.getVariantBySku("RACE-0").applyChannelStatus("WEB", "HIDDEN");
                    }));
                    await(secondLoaded);
                    var blocked = lab.transactions.execute(status -> {
                        firstPid.set(lab.backendPid());
                        var family = lab.load(id);
                        family.getVariantBySku("RACE-0").setName("First writer");
                        lab.repository.save(family);
                        lab.flush();
                        firstFlushed.countDown();
                        return lab.awaitBlock(firstPid.get(), secondPid.get());
                    });
                    assertThat(firstPid.get()).isNotEqualTo(secondPid.get());
                    var outcome = second.get(20, TimeUnit.SECONDS);
                    System.out.printf("LOCK holder=%d waiter=%d observed=%s second=%s final=%s%n",
                            firstPid.get(), secondPid.get(), blocked, outcome, lab.observe(id));
                } finally {
                    firstFlushed.countDown();
                    executor.shutdownNow();
                    assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
                }
            }
        }
    }

    @Test
    void observesExistingSkuHoldCommand() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var lab = new Lab(application);
                UUID id = lab.seed("RACE", 2);
                var variant = application.getBean(VariantStateManagementService.class).suspendVariant("RACE-0", "QUALITY-CHECK");
                var saved = lab.load(id).getVariantBySku("RACE-0");
                System.out.printf("SKU_HOLD returned=%s/%s stored=%s/%s familyVersion=%d%n",
                        variant.getLifecycleState(), variant.getActiveSuspensionReasons(), saved.getLifecycleState(),
                        saved.getActiveSuspensionReasons(), lab.observe(id).version());
            }
        }
    }

    @Test
    void measuresPointLookupAndSingleSkuSaveAtIncreasingFamilySizes() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var lab = new Lab(application);
                var statistics = lab.entities.unwrap(SessionFactory.class).getStatistics();
                statistics.setStatisticsEnabled(true);
                for (int size : List.of(1, 10, 100, 300)) {
                    String code = "GRAPH-" + size;
                    lab.seed(code, size);
                    String sku = code + "-0";
                    lab.repository.findBySku(sku).orElseThrow();
                    statistics.clear();
                    long readStart = System.nanoTime();
                    var family = lab.repository.findBySku(sku).orElseThrow();
                    var read = Costs.capture(statistics, readStart);
                    assertThat(family.getVariants()).hasSize(size);
                    family.getVariantBySku(sku).setName("Edited child");
                    statistics.clear();
                    long writeStart = System.nanoTime();
                    lab.repository.save(family);
                    var write = Costs.capture(statistics, writeStart);
                    var reloaded = lab.load(family.getId());
                    assertThat(reloaded.getVariantBySku(sku).getName()).isEqualTo("Edited child");
                    System.out.printf("GRAPH size=%d read=%s write=%s familyVersion=%d->%d%n",
                            size, read, write, family.getVersion(), reloaded.getVersion());
                }
            }
        }
    }

    private record Observation(long version, Set<String> holds, String firstName, Map<String, String> firstChannels,
                               Map<String, String> secondChannels) {
        static Observation of(ProductFamily family) {
            var first = family.getVariantBySku("RACE-0");
            return new Observation(family.getVersion(), Set.copyOf(family.getActiveSuspensionReasons()), first.getName(),
                    Map.copyOf(first.getChannelStatusMap()), Map.copyOf(family.getVariantBySku("RACE-1").getChannelStatusMap()));
        }
    }

    private record Attempt(String boundary, String exception, String cause, String sqlState) {
        static Attempt failure(String boundary, RuntimeException exception) {
            Throwable cause = exception;
            String sqlState = null;
            while (cause.getCause() != null) {
                cause = cause.getCause();
                if (cause instanceof SQLException sqlException) {
                    sqlState = sqlException.getSQLState();
                }
            }
            return new Attempt(boundary, exception.getClass().getSimpleName(), cause.getClass().getSimpleName(), sqlState);
        }
    }

    private record Costs(long statements, long entities, long collectionFetches, long entityUpdates, long elapsedMicros) {
        static Costs capture(Statistics statistics, long start) {
            return new Costs(statistics.getPrepareStatementCount(), statistics.getEntityLoadCount(),
                    statistics.getCollectionFetchCount(), statistics.getEntityUpdateCount(), (System.nanoTime() - start) / 1_000);
        }
    }

    private static final class Lab {
        final ProductRepository repository;
        final JdbcTemplate jdbc;
        final EntityManagerFactory entities;
        final TransactionTemplate transactions;

        Lab(ConfigurableApplicationContext application) {
            repository = application.getBean(ProductRepository.class);
            jdbc = application.getBean(JdbcTemplate.class);
            entities = application.getBean(EntityManagerFactory.class);
            transactions = new TransactionTemplate(application.getBean(PlatformTransactionManager.class));
            transactions.setTimeout(20);
        }

        UUID seed(String code, int count) {
            var family = ProductFamily.createDraft(code, "Fixture family", null, null, Map.of());
            for (int index = 0; index < count; index++) {
                family.addVariant(new Variant(UUID.randomUUID(), code + "-" + index, "SKU " + index,
                        BigDecimal.ONE, "USD", null, Map.of(), List.of(), true));
            }
            repository.save(family);
            return family.getId();
        }

        ProductFamily load(UUID id) {
            return repository.findById(id).orElseThrow();
        }

        Observation observe(UUID id) {
            return Observation.of(load(id));
        }

        int backendPid() {
            return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
        }

        void flush() {
            Objects.requireNonNull(EntityManagerFactoryUtils.getTransactionalEntityManager(entities)).flush();
        }

        Attempt attempt(UUID id, Consumer<ProductFamily> mutation) {
            var boundary = new AtomicReference<>("begin/read");
            try {
                transactions.executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL lock_timeout = '8s'");
                    var family = load(id);
                    boundary.set("mutation");
                    mutation.accept(family);
                    boundary.set("save");
                    repository.save(family);
                    boundary.set("flush");
                    flush();
                    boundary.set("commit");
                });
                return new Attempt("committed", null, null, null);
            } catch (DataAccessException | TransactionException | PersistenceException exception) {
                return Attempt.failure(boundary.get(), exception);
            }
        }

        boolean awaitBlock(int holder, int waiter) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            do {
                if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holder, waiter))) {
                    return true;
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while observing PostgreSQL locks", exception);
                }
            } while (System.nanoTime() < deadline);
            return false;
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).as("probe interleaving reached its checkpoint").isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while coordinating the write probe", exception);
        }
    }
}
