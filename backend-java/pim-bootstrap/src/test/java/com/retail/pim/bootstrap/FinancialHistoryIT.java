package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.services.FinancialMasterDataUseCase;
import com.retail.pim.catalog.domain.model.FinancialAttributeHistory;
import com.retail.pim.shared.exceptions.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialHistoryIT {
    private static final Instant FIRST = Instant.parse("2024-10-01T00:00:00Z");
    private static final Instant NEXT = Instant.parse("2024-11-01T00:00:00Z");
    private static final String SKU = "FIN-HISTORY";

    @Test
    void preservesEffectiveHistoryAndRollsBackRejectedWrites() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var app = database.startApplication()) {
                var service = app.getBean(FinancialMasterDataUseCase.class);
                var first = write(service, SKU, "EACH", FIRST, "ORIGINAL");
                var next = write(service, " fin-history ", " each ", NEXT, "CORRECTED");
                write(service, SKU, "CASE", FIRST, "OTHER_UOM");

                var before = service.getHistoricalSnapshot(SKU, "EACH", NEXT.minusSeconds(1)).orElseThrow();
                assertThat(before.getId()).isEqualTo(first.getId());
                assertThat(before.getEffectiveTo()).isEqualTo(NEXT);
                assertThat(before.getCreatedAt()).isEqualTo(first.getCreatedAt());
                assertThat(before.getCreatedAt()).isAfter(NEXT);
                assertThat(service.getHistoricalSnapshot(SKU, "EACH", NEXT).orElseThrow().getId())
                        .isEqualTo(next.getId());
                assertThat(service.getHistoricalSnapshot(SKU, "EACH", FIRST.minusSeconds(1))).isEmpty();

                assertThatThrownBy(() -> write(service, SKU, "EACH", FIRST.plusSeconds(100), "BACKDATED"))
                        .isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> write(service, SKU, "EACH", NEXT, "SAME_TIME"))
                        .isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> write(service, SKU, "EACH", NEXT.plusSeconds(100), "X".repeat(51)))
                        .isInstanceOf(DataIntegrityViolationException.class);
                var tail = service.getHistoricalSnapshot(SKU, "EACH", NEXT.plusSeconds(100)).orElseThrow();
                assertThat(tail.getId()).isEqualTo(next.getId());
                assertThat(tail.getEffectiveTo()).isEqualTo(FinancialAttributeHistory.INFINITY);
                var jdbc = app.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
                assertThatThrownBy(() -> jdbc.update("""
                        INSERT INTO catalog.financial_attribute_history
                            (sku, uom_tier, length_cm, width_cm, height_cm, gross_weight_kg,
                             tax_band, customs_hsn_code, effective_from, effective_to)
                        SELECT lower(sku), lower(uom_tier), length_cm, width_cm, height_cm, gross_weight_kg,
                               tax_band, customs_hsn_code, effective_from, effective_to
                        FROM catalog.financial_attribute_history WHERE id = ?
                        """, tail.getId())).isInstanceOf(DataIntegrityViolationException.class);
                assertThat(service.getHistory(SKU)).hasSize(3);
                var scheduled = write(service, SKU, "EACH", Instant.now().plusSeconds(86400), "SCHEDULED");
                assertThat(service.getCurrentActive(SKU, "EACH").orElseThrow().getId()).isEqualTo(tail.getId());
                assertThat(service.getHistoricalSnapshot(SKU, "EACH", scheduled.getEffectiveFrom()).orElseThrow()
                        .getId()).isEqualTo(scheduled.getId());
            }
        }
    }

    @Test
    void competingFirstWritesAllowOnlyOnePeriodForTheSameScope() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var app = database.startApplication()) {
                var service = app.getBean(FinancialMasterDataUseCase.class);
                var start = new CountDownLatch(2);
                var executor = Executors.newFixedThreadPool(2);
                try {
                    var writes = List.of("ONE", "TWO").stream().map(tax -> executor.submit(() -> {
                        start.countDown();
                        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Writers did not start");
                        try {
                            write(service, SKU, "EACH", FIRST, tax);
                            return true;
                        } catch (DataIntegrityViolationException | DomainException conflict) {
                            return false;
                        }
                    })).toList();
                    assertThat(List.of(writes.get(0).get(15, TimeUnit.SECONDS),
                            writes.get(1).get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(true, false);
                    assertThat(service.getHistory(SKU)).hasSize(1);
                } finally {
                    executor.shutdownNow();
                }
            }
        }
    }

    private static FinancialAttributeHistory write(FinancialMasterDataUseCase service, String sku, String tier,
                                                   Instant effective, String tax) {
        return service.recordFinancialAttributes(sku, tier, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                BigDecimal.ONE, tax, "HSN-FIXTURE", effective);
    }
}
