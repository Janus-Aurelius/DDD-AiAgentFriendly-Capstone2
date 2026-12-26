package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.services.FamilyHoldManagementService;
import com.retail.pim.catalog.application.services.VariantDecommissionService;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogWriteConflictIT {

    @Test
    void staleWritesCannotSilentlyReplaceSkuEditsOrHolds() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var repository = application.getBean(ProductRepository.class);
                var jdbc = application.getBean(JdbcTemplate.class);
                var transactions = new TransactionTemplate(application.getBean(PlatformTransactionManager.class));
                transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                for (String suffix : List.of("FIRST", "SECOND")) {
                    var family = seed(repository, "RACE-" + suffix, 2);
                    String firstSku = family.getCode() + "-FIRST";
                    String editedSku = family.getCode() + "-" + suffix;
                    rejectStaleWrite(repository, transactions, jdbc, family.getId(),
                            winner -> {
                                winner.getVariantBySku(firstSku).setName("First writer");
                                var saved = repository.save(winner);
                                assertThat(saved.getVersion()).isGreaterThan(winner.getVersion());
                                assertThat(saved.getVariantBySku(firstSku).getPublishedVersion())
                                        .isEqualTo(winner.getVariantBySku(firstSku).getPublishedVersion());
                            },
                            stale -> stale.getVariantBySku(editedSku).applyChannelStatus("WEB", "HIDDEN"));
                    var committed = load(repository, family.getId());
                    assertThat(committed.getVariantBySku(firstSku).getName()).isEqualTo("First writer");
                    assertThat(committed.getVariantBySku(editedSku).getChannelStatusMap()).doesNotContainKey("WEB");

                    committed.getVariantBySku(editedSku).applyChannelStatus("WEB", "HIDDEN");
                    repository.save(committed);
                    var retried = load(repository, family.getId());
                    assertThat(retried.getVariantBySku(firstSku).getName()).isEqualTo("First writer");
                    assertThat(retried.getVariantBySku(editedSku).getChannelStatusMap()).containsEntry("WEB", "HIDDEN");
                }

                var family = seed(repository, "LAST", 1);
                UUID familyId = family.getId();
                var holds = application.getBean(FamilyHoldManagementService.class);
                var decommission = application.getBean(VariantDecommissionService.class);
                rejectStaleWrite(repository, transactions, jdbc, familyId,
                        winner -> holds.applyHold(familyId, "LEGAL", winner.getVersion()),
                        stale -> {
                            stale.getVariantBySku("LAST-FIRST").transitionTo(VariantLifecycleState.SKU_DISCONTINUED);
                            stale.evaluateVariantCount(stale.countActiveVariants());
                        });
                var held = load(repository, familyId);
                assertThat(held.getActiveSuspensionReasons()).containsExactly("LEGAL");
                assertThat(held.getVariantBySku("LAST-FIRST").getLifecycleState())
                        .isNotEqualTo(VariantLifecycleState.SKU_DISCONTINUED);

                decommission.decommissionVariant("LAST-FIRST", "Fixture retirement");
                var retired = load(repository, familyId);
                assertThat(retired.getActiveSuspensionReasons()).containsExactlyInAnyOrder("LEGAL", "NO_ACTIVE_VARIANTS");
                assertThat(retired.getVariantBySku("LAST-FIRST").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_DISCONTINUED);
            }
        }
    }

    private static void rejectStaleWrite(ProductRepository repository, TransactionTemplate transactions,
                                         JdbcTemplate jdbc, UUID id, Consumer<ProductFamily> winningWrite,
                                         Consumer<ProductFamily> staleEdit) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(outer -> {
            int stalePid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
            var stale = load(repository, id);
            transactions.executeWithoutResult(inner -> {
                assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isNotEqualTo(stalePid);
                winningWrite.accept(load(repository, id));
            });
            staleEdit.accept(stale);
            repository.save(stale);
        })).isInstanceOf(OptimisticLockingFailureException.class);
    }

    private static ProductFamily seed(ProductRepository repository, String code, int count) {
        var family = ProductFamily.createDraft(code, "Fixture family", null, null, Map.of());
        for (String suffix : List.of("FIRST", "SECOND").subList(0, count)) {
            var variant = new Variant(UUID.randomUUID(), code + "-" + suffix, "Original " + suffix,
                    BigDecimal.ONE, "USD", null, Map.of(), List.of(), true);
            family.addVariant(variant);
        }
        return repository.save(family);
    }

    private static ProductFamily load(ProductRepository repository, UUID id) {
        return repository.findById(id).orElseThrow();
    }
}
