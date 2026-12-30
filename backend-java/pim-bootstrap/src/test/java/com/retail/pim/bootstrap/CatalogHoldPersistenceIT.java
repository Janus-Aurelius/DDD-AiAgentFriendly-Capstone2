package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.services.FamilyHoldManagementService;
import com.retail.pim.catalog.application.services.VariantStateManagementService;
import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.shared.exceptions.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogHoldPersistenceIT {
    private static final String SKU = "HOLD-SKU";
    private static final String DERIVED = "NO_ACTIVE_VARIANTS";

    @Test
    void persistsStateAndReasonsTogetherAcrossRestartAndExplicitClearance() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            UUID id;
            try (var app = database.startApplication()) {
                var repository = app.getBean(ProductRepository.class);
                var commands = app.getBean(VariantStateManagementService.class);
                var holds = app.getBean(FamilyHoldManagementService.class);
                id = seed(repository).getId();
                assertThat(commands.suspendVariant(SKU, " QUALITY ").getActiveSuspensionReasons())
                        .containsExactly("QUALITY");
                commands.suspendVariant(SKU, "SAFETY");
                holds.applyHold(id, "LEGAL", null);
                holds.liftHold(id, DERIVED, null);
                assertThat(load(repository, id).getActiveSuspensionReasons()).containsExactlyInAnyOrder(DERIVED, "LEGAL");
            }
            try (var app = database.startApplication()) {
                var repository = app.getBean(ProductRepository.class);
                var commands = app.getBean(VariantStateManagementService.class);
                var holds = app.getBean(FamilyHoldManagementService.class);
                var suspended = load(repository, id);
                assertThat(suspended.getLifecycleState()).isEqualTo(FamilyLifecycleState.FAMILY_SUSPENDED);
                assertThat(suspended.getVariantBySku(SKU).getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_SUSPENDED);
                assertThat(suspended.getVariantBySku(SKU).getActiveSuspensionReasons())
                        .containsExactlyInAnyOrder("QUALITY", "SAFETY");

                commands.restoreVariant(SKU, "QUALITY");
                var partiallyCleared = load(repository, id);
                assertThat(partiallyCleared.getVariantBySku(SKU).getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_SUSPENDED);
                assertThat(partiallyCleared.getVariantBySku(SKU).getActiveSuspensionReasons()).containsExactly("SAFETY");
                commands.restoreVariant(SKU, "QUALITY");
                assertThat(load(repository, id).getVersion()).isEqualTo(partiallyCleared.getVersion());

                commands.restoreVariant(SKU, "SAFETY");
                var restored = load(repository, id);
                assertThat(restored.getVariantBySku(SKU).getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_ACTIVE);
                assertThat(restored.getVariantBySku(SKU).getActiveSuspensionReasons()).isEmpty();
                assertThat(restored.getActiveSuspensionReasons()).containsExactly("LEGAL");
                assertThat(restored.getLifecycleState()).isEqualTo(FamilyLifecycleState.FAMILY_SUSPENDED);
                assertThat(holds.liftHold(id, "LEGAL", restored.getVersion()).getLifecycleState())
                        .isEqualTo(FamilyLifecycleState.FAMILY_PUBLISHED);
            }
        }
    }

    @Test
    void rollbackConflictAndUnknownHistoryCannotCreateStateOnlyChanges() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var app = database.startApplication()) {
                var repository = app.getBean(ProductRepository.class);
                var commands = app.getBean(VariantStateManagementService.class);
                var holds = app.getBean(FamilyHoldManagementService.class);
                var transactions = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                UUID id = seed(repository).getId();
                transactions.executeWithoutResult(tx -> {
                    commands.suspendVariant(SKU, "ROLLBACK");
                    tx.setRollbackOnly();
                });

                assertThatThrownBy(() -> transactions.executeWithoutResult(outer -> {
                    var stale = load(repository, id);
                    transactions.executeWithoutResult(inner -> holds.applyHold(id, "LEGAL", stale.getVersion()));
                    commands.suspendVariant(SKU, "CONFLICT");
                })).isInstanceOf(OptimisticLockingFailureException.class);
                var current = load(repository, id);
                assertThat(current.getVariantBySku(SKU).getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_ACTIVE);
                assertThat(current.getVariantBySku(SKU).getActiveSuspensionReasons()).isEmpty();
                assertThat(current.getActiveSuspensionReasons()).containsExactly("LEGAL");

                var historical = current.getVariantBySku(SKU);
                historical.transitionTo(VariantLifecycleState.SKU_SUSPENDED);
                repository.save(current);
                commands.restoreVariant(SKU, "UNVERIFIED");
                assertThatThrownBy(() -> commands.suspendVariant(SKU, "NEW"))
                        .isInstanceOf(DomainException.class).hasMessageContaining("reconciliation");
                var unchanged = load(repository, id).getVariantBySku(SKU);
                assertThat(unchanged.getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_SUSPENDED);
                assertThat(unchanged.getActiveSuspensionReasons()).isEmpty();
            }
        }
    }

    private static ProductFamily seed(ProductRepository repository) {
        var family = new ProductFamily(UUID.randomUUID(), "HOLD-FAMILY", "Hold fixture", null, Map.of(), null,
                ProductLifecycleState.PUBLISHED, Map.of(), null, 1, 0L, Set.of(), FamilyLifecycleState.FAMILY_PUBLISHED);
        family.addVariant(new Variant(UUID.randomUUID(), SKU, "Fixture SKU", BigDecimal.ONE,
                "USD", null, Map.of(), List.of(), true));
        return repository.save(family);
    }

    private static ProductFamily load(ProductRepository repository, UUID id) {
        return repository.findById(id).orElseThrow();
    }
}
