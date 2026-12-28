package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogProductFacts;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.commands.PublishProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.shared.exceptions.DomainException;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogRestorationIT {

    @Test
    void publishedFamilyAndVariantsReloadWithoutChangingStoredState() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            ProductFamily published;
            long outboxRows;
            try (var application = database.startApplication()) {
                var lifecycle = application.getBean(ProductLifecycleService.class);
                var jdbc = application.getBean(JdbcTemplate.class);
                var repository = application.getBean(ProductRepository.class);
                UUID id = createApprovedProduct(lifecycle);
                var approved = repository.findById(id).orElseThrow();
                var facts = application.getBean(CatalogProductFacts.class).findById(id).orElseThrow();
                assertThat(facts.categoryId()).isEqualTo(approved.getCategoryId());
                assertThat(facts.productVersion()).isEqualTo(approved.getVersion());
                assertThat(facts.attributes()).isEqualTo(approved.getAttributes());
                assertThat(application.getBean(CatalogProductFacts.class).findById(UUID.randomUUID())).isEmpty();
                lifecycle.publishProduct(new PublishProductCommand(id, "fixture-publisher"));

                published = repository.findById(id).orElseThrow();
                assertThat(published.getStatus()).isEqualTo(ProductLifecycleState.PUBLISHED);
                assertThat(published.getLifecycleState()).isEqualTo(FamilyLifecycleState.FAMILY_PUBLISHED);
                assertThat(published.getCreatedAt()).isEqualTo(approved.getCreatedAt());
                assertThat(published.getPublishedSnapshot()).containsEntry("publishedSkus", List.of("READY-SKU"));
                assertThat(published.getVariantSkus()).containsExactlyInAnyOrder("READY-SKU", "DRAFT-SKU");
                assertThat(published.getVariantBySku("READY-SKU").getId())
                        .isEqualTo(approved.getVariantBySku("READY-SKU").getId());
                assertThat(published.getVariantBySku("READY-SKU").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_ACTIVE);
                assertThat(published.getVariantBySku("DRAFT-SKU").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_DRAFT);
                assertThat(published.getDomainEvents()).isEmpty();
                assertStoredTimestamps(jdbc, published);

                assertThat(publishEventCount(jdbc, id)).isEqualTo(1);
                outboxRows = outboxCount(jdbc, id);
                assertThatThrownBy(() -> lifecycle.addVariant(id, draftVariant("UNATTACHED-SKU")))
                        .isInstanceOf(DomainException.class)
                        .hasMessageContaining("Cannot directly add variants to a live PUBLISHED product");
                assertThatThrownBy(() -> published.getVariantBySku("READY-SKU").transitionTo(VariantLifecycleState.SKU_DRAFT))
                        .isInstanceOf(DomainException.class)
                        .hasMessageContaining("Invalid variant FSM transition");
                assertThat(outboxCount(jdbc, id)).isEqualTo(outboxRows);
            }

            database.applyScript("10-catalog-release-history.sql");
            try (var restarted = database.startApplication()) {
                var repository = restarted.getBean(ProductRepository.class);
                var jdbc = restarted.getBean(JdbcTemplate.class);
                var reloaded = repository.findBySku("READY-SKU").orElseThrow();
                assertThat(reloaded).usingRecursiveComparison().isEqualTo(published);
                assertThat(reloaded.getDomainEvents()).isEmpty();
                assertThat(restarted.getBean(CatalogReleaseHistory.class).find(published.getId(), 1)).isEmpty();
                assertThat(outboxCount(jdbc, published.getId())).isEqualTo(outboxRows);
            }
        }
    }

    @Test
    void rollingBackPublicationLeavesNoSnapshotOrOutboxEvent() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var lifecycle = application.getBean(ProductLifecycleService.class);
                var jdbc = application.getBean(JdbcTemplate.class);
                var transactions = new TransactionTemplate(application.getBean(PlatformTransactionManager.class));
                var entityManagerFactory = application.getBean(EntityManagerFactory.class);
                UUID id = createApprovedProduct(lifecycle);
                long outboxRows = outboxCount(jdbc, id);

                transactions.executeWithoutResult(transaction -> {
                    lifecycle.publishProduct(new PublishProductCommand(id, "fixture-publisher"));
                    EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory).flush();
                    assertThat(jdbc.queryForObject("SELECT published_snapshot IS NOT NULL FROM catalog.product_family WHERE id = ?",
                            Boolean.class, id)).isTrue();
                    assertThat(publishEventCount(jdbc, id)).isEqualTo(1);
                    transaction.setRollbackOnly();
                });

                var reloaded = lifecycle.getProductById(id);
                assertThat(reloaded.getStatus()).isEqualTo(ProductLifecycleState.APPROVED);
                assertThat(reloaded.getPublishedSnapshot()).isNull();
                assertThat(reloaded.getDomainEvents()).isEmpty();
                assertThat(outboxCount(jdbc, id)).isEqualTo(outboxRows);
                assertThat(publishEventCount(jdbc, id)).isZero();
            }
        }
    }

    private static UUID createApprovedProduct(ProductLifecycleService lifecycle) {
        var draft = lifecycle.createDraftProduct(new CreateDraftProductCommand(
                "RESTORE-FAMILY", "Fixture family", "Synthetic catalog fixture", null, Map.of(), null));
        UUID id = draft.getId();
        var dimensions = new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm");
        lifecycle.addVariant(id, new Variant(UUID.randomUUID(), "READY-SKU", "Ready variant", BigDecimal.TEN, "USD",
                dimensions, Map.of(), List.of(DigitalAsset.primaryImage("https://example.invalid/fixture.png")), true));
        lifecycle.addVariant(id, draftVariant("DRAFT-SKU"));
        lifecycle.enrichProduct(id, Map.of("en", "Fixture description"), Map.of(
                "description_quality", AttributeValue.ofString("HIGH")));
        lifecycle.approveProduct(id);
        return id;
    }

    private static Variant draftVariant(String sku) {
        return new Variant(UUID.randomUUID(), sku, "Draft variant", BigDecimal.TEN, "USD",
                null, Map.of(), List.of(), false);
    }

    private static void assertStoredTimestamps(JdbcTemplate jdbc, ProductFamily family) {
        assertThat(List.of(family.getCreatedAt(), family.getUpdatedAt())).isEqualTo(jdbc.queryForObject(
                "SELECT created_at, updated_at FROM catalog.product_family WHERE id = ?",
                (row, index) -> List.of(row.getTimestamp(1).toInstant(), row.getTimestamp(2).toInstant()), family.getId()));
        for (Variant variant : family.getVariants()) {
            List<Instant> stored = jdbc.queryForObject("SELECT created_at, updated_at FROM catalog.product_variant WHERE id = ?",
                    (row, index) -> List.of(row.getTimestamp(1).toInstant(), row.getTimestamp(2).toInstant()), variant.getId());
            assertThat(List.of(variant.getCreatedAt(), variant.getUpdatedAt())).isEqualTo(stored);
        }
    }

    private static long outboxCount(JdbcTemplate jdbc, UUID productId) {
        return jdbc.queryForObject("SELECT count(*) FROM catalog.outbox_event WHERE aggregate_id = ?", Long.class, productId);
    }

    private static long publishEventCount(JdbcTemplate jdbc, UUID productId) {
        return jdbc.queryForObject("SELECT count(*) FROM catalog.outbox_event WHERE aggregate_id = ? AND event_type = 'ProductPublished'",
                Long.class, productId);
    }
}
