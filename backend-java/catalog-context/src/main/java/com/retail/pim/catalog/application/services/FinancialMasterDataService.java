package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.domain.model.FinancialAttributeHistory;
import com.retail.pim.catalog.domain.repository.FinancialTemporalAuditRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Effective-time history for financial and logistics attributes (CUJ 7).
 * The creation timestamp records when the snapshot was written.
 */
@Service
public class FinancialMasterDataService implements FinancialMasterDataUseCase {

    private static final Logger log = LoggerFactory.getLogger(FinancialMasterDataService.class);

    private final FinancialTemporalAuditRepository financialAuditRepository;

    public FinancialMasterDataService(FinancialTemporalAuditRepository financialAuditRepository) {
        this.financialAuditRepository = financialAuditRepository;
    }

    /**
     * Effective-time close-and-insert:
     * 1. Closes the currently active record by setting effective_to = effectiveFrom.
     * 2. Inserts a new record active from effectiveFrom with the application’s open-ended sentinel.
     */
    @Override
    @Transactional
    public FinancialAttributeHistory recordFinancialAttributes(
            String sku,
            String uomTier,
            BigDecimal lengthCm,
            BigDecimal widthCm,
            BigDecimal heightCm,
            BigDecimal grossWeightKg,
            String taxBand,
            String customsHsnCode,
            Instant effectiveFrom) {

        Instant recordedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant effectiveDate = effectiveFrom == null ? recordedAt : effectiveFrom.truncatedTo(ChronoUnit.MICROS);

        FinancialAttributeHistory newRecord = new FinancialAttributeHistory(
                UUID.randomUUID(),
                sku,
                uomTier,
                lengthCm,
                widthCm,
                heightCm,
                grossWeightKg,
                taxBand,
                customsHsnCode,
                effectiveDate,
                FinancialAttributeHistory.INFINITY,
                recordedAt
        );

        // Close the open tail before inserting its successor.
        Optional<FinancialAttributeHistory> currentActive = financialAuditRepository.findCurrentActive(newRecord.getSku(), newRecord.getUomTier());
        if (currentActive.isPresent()) {
            FinancialAttributeHistory existing = currentActive.get();
            existing.closeEffectivePeriod(effectiveDate);
            financialAuditRepository.save(existing);
            log.info("Closed previous active period for SKU [{}], UOM [{}] at [{}]", sku, uomTier, effectiveDate);
        }

        FinancialAttributeHistory saved = financialAuditRepository.save(newRecord);
        log.info("Created new temporal financial record for SKU [{}], UOM [{}], effectiveFrom [{}]",
                sku, uomTier, effectiveDate);

        return saved;
    }

    /**
     * Executes point-in-time temporal snapshot query.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<FinancialAttributeHistory> getHistoricalSnapshot(String sku, String uomTier, Instant asOf) {
        Instant queryTime = asOf != null ? asOf : Instant.now();
        return financialAuditRepository.findHistoricalSnapshot(sku, uomTier, queryTime);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FinancialAttributeHistory> getCurrentActive(String sku, String uomTier) {
        return getHistoricalSnapshot(sku, uomTier, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public List<FinancialAttributeHistory> getHistory(String sku) {
        return financialAuditRepository.findHistoryBySku(sku);
    }
}
