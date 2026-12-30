package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.infrastructure.persistence.PostgresCatalogReleaseHistory;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogReleaseHistoryIT {
    @Test
    void keepsExactVersionsAcrossLaterReleasesRollbackAndRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("10-catalog-release-history.sql");
            UUID category = UUID.randomUUID();
            UUID member = UUID.randomUUID();
            UUID familyId;
            CatalogReleaseHistory.Release first;
            CatalogReleaseHistory.Release second;
            try (var application = database.startApplication()) {
                var transactions = new TransactionTemplate(application.getBean(PlatformTransactionManager.class));
                var repository = application.getBean(ProductRepository.class);
                var history = application.getBean(PostgresCatalogReleaseHistory.class);
                var family = ProductFamily.createDraft("HISTORY-FAMILY", "History fixture", "", category, Map.of());
                familyId = family.getId();
                transactions.executeWithoutResult(status -> repository.save(family));
                assertThat(history.current(familyId, "VN", "ONLINE")).isEmpty();

                var content = application.getBean(ObjectMapper.class).createObjectNode();
                content.putArray("members").addObject().put("id", member.toString()).put("revision", 4)
                        .putObject("attributes").put("capacityMl", 350).put("insulated", true);
                var expected = content.deepCopy();
                first = transactions.execute(status ->
                        history.append(familyId, category, 2, "VN", "ONLINE", "fixture", "publisher", content));
                content.putArray("members");
                assertThat(first.payload()).isEqualTo(expected);
                assertThat(history.find(familyId, 1)).contains(first);
                assertThat(history.current(familyId, "VN", "ONLINE")).contains(first);

                content.withArray("members").addObject().put("id", UUID.randomUUID().toString()).put("revision", 1);
                second = transactions.execute(status ->
                        history.append(familyId, category, 3, "VN", "ONLINE", "fixture", "publisher", content));
                assertThat(second.version()).isEqualTo(2);
                transactions.executeWithoutResult(status -> {
                    history.append(familyId, category, 3, "VN", "STORE", "fixture", "publisher", content);
                    status.setRollbackOnly();
                });
            }
            try (var restarted = database.startApplication()) {
                var history = restarted.getBean(CatalogReleaseHistory.class);
                assertThat(history.find(familyId, 1)).contains(first);
                assertThat(history.find(familyId, 2)).contains(second);
                assertThat(history.find(familyId, 3)).isEmpty();
                assertThat(history.current(familyId, "vn", "online")).contains(second);
                assertThat(history.current(familyId, "VN", "STORE")).isEmpty();
            }
        }
    }

    @Test
    void concurrentScopesAllocateDistinctFamilyVersions() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("10-catalog-release-history.sql");
            try (var application = database.startApplication()) {
                var transactions = new TransactionTemplate(application.getBean(PlatformTransactionManager.class));
                var repository = application.getBean(ProductRepository.class);
                var history = application.getBean(PostgresCatalogReleaseHistory.class);
                var json = application.getBean(ObjectMapper.class);
                var category = UUID.randomUUID();
                var family = ProductFamily.createDraft("CONCURRENT", "Concurrent fixture", "", category, Map.of());
                transactions.executeWithoutResult(status -> repository.save(family));

                var ready = new CountDownLatch(2);
                var executor = Executors.newFixedThreadPool(2);
                try {
                    var online = executor.submit(append(history, transactions, json, ready, family, "ONLINE"));
                    var store = executor.submit(append(history, transactions, json, ready, family, "STORE"));
                    var onlineRelease = online.get(15, TimeUnit.SECONDS);
                    var storeRelease = store.get(15, TimeUnit.SECONDS);
                    assertThat(java.util.List.of(onlineRelease.version(), storeRelease.version()))
                            .containsExactlyInAnyOrder(1L, 2L);
                    assertThat(history.current(family.getId(), "VN", "ONLINE")).contains(onlineRelease);
                    assertThat(history.current(family.getId(), "VN", "STORE")).contains(storeRelease);
                } finally {
                    executor.shutdownNow();
                }
            }
        }
    }

    private static Callable<CatalogReleaseHistory.Release> append(PostgresCatalogReleaseHistory history,
            TransactionTemplate transactions, ObjectMapper json, CountDownLatch ready, ProductFamily family,
            String channel) {
        return () -> {
            ready.countDown();
            if (!ready.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent release did not start");
            }
            return transactions.execute(status -> history.append(family.getId(), family.getCategoryId(), 1,
                    "VN", channel, "fixture", "publisher", json.createObjectNode()));
        };
    }
}
