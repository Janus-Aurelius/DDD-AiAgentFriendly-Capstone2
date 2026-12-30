package com.retail.pim.compliance.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.compliance.domain.model.ComplianceReport;
import com.retail.pim.compliance.domain.model.ComplianceViolation;
import com.retail.pim.compliance.infrastructure.persistence.entity.ComplianceReportJpaEntity;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts.Severity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresComplianceReportRepositoryTest {

    private SpringDataComplianceReportRepository jpaRepository;
    private PostgresComplianceReportRepository repository;

    @BeforeEach
    void setUp() {
        jpaRepository = mock(SpringDataComplianceReportRepository.class);
        repository = new PostgresComplianceReportRepository(jpaRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("save and findById should round-trip ComplianceReport with serialized violations")
    void shouldSaveAndFindByIdWithViolations() {
        UUID productId = UUID.randomUUID();
        ComplianceReport report = ComplianceReport.create(
                productId,
                3L,
                "SKU-100",
                "EU",
                "AMAZON",
                2,
                List.of(new ComplianceViolation("RULE_1", "Voltage missing", Severity.BLOCKING))
        );

        when(jpaRepository.save(any(ComplianceReportJpaEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ComplianceReport saved = repository.save(report);
        assertEquals(report.getId(), saved.getId());

        ArgumentCaptor<ComplianceReportJpaEntity> captor = ArgumentCaptor.forClass(ComplianceReportJpaEntity.class);
        verify(jpaRepository).save(captor.capture());
        ComplianceReportJpaEntity entity = captor.getValue();

        when(jpaRepository.findById(report.getId())).thenReturn(Optional.of(entity));
        Optional<ComplianceReport> found = repository.findById(report.getId());

        assertTrue(found.isPresent());
        assertEquals(productId, found.get().getProductId());
        assertEquals(3L, found.get().getProductVersion());
        assertEquals("EU", found.get().getTargetLocale());
        assertEquals("AMAZON", found.get().getTargetChannel());
        assertEquals(1, found.get().getViolations().size());
        assertEquals("RULE_1", found.get().getViolations().get(0).getRuleId());
        assertEquals(Severity.BLOCKING, found.get().getViolations().get(0).getSeverity());
    }

    @Test
    @DisplayName("findLatestByProductIdAndTarget should normalize locale and channel to uppercase")
    void shouldNormalizeLocaleAndChannelOnLookup() {
        UUID productId = UUID.randomUUID();
        when(jpaRepository.findFirstByProductIdAndTargetLocaleIgnoreCaseAndTargetChannelIgnoreCaseOrderByEvaluatedAtDesc(
                productId, "GLOBAL", "ALL")).thenReturn(Optional.empty());

        Optional<ComplianceReport> result = repository.findLatestByProductIdAndTarget(productId, null, null);
        assertTrue(result.isEmpty());
        verify(jpaRepository).findFirstByProductIdAndTargetLocaleIgnoreCaseAndTargetChannelIgnoreCaseOrderByEvaluatedAtDesc(
                productId, "GLOBAL", "ALL");
    }
}
