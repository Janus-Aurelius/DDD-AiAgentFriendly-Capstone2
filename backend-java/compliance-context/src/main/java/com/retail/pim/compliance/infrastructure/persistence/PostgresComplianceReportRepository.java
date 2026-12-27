package com.retail.pim.compliance.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.compliance.domain.model.ComplianceReport;
import com.retail.pim.compliance.domain.model.ComplianceViolation;
import com.retail.pim.compliance.domain.repository.ComplianceReportRepository;
import com.retail.pim.compliance.infrastructure.persistence.entity.ComplianceReportJpaEntity;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts.Severity;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL / JPA implementation of ComplianceReportRepository.
 */
@Repository
@Primary
public class PostgresComplianceReportRepository implements ComplianceReportRepository {

    private final SpringDataComplianceReportRepository jpaRepository;
    private final ObjectMapper objectMapper;

    public PostgresComplianceReportRepository(SpringDataComplianceReportRepository jpaRepository,
                                              ObjectMapper objectMapper) {
        this.jpaRepository = jpaRepository;
        this.objectMapper = objectMapper;
    }

    private record ViolationRecord(String ruleId, String message, Severity severity) {}

    @Override
    @Transactional
    public ComplianceReport save(ComplianceReport report) {
        if (report == null) {
            throw new IllegalArgumentException("ComplianceReport cannot be null");
        }
        ComplianceReportJpaEntity entity = toEntity(report);
        ComplianceReportJpaEntity saved = jpaRepository.save(entity);
        return toDomain(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ComplianceReport> findById(UUID id) {
        if (id == null) return Optional.empty();
        return jpaRepository.findById(id).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceReport> findByProductId(UUID productId) {
        if (productId == null) return List.of();
        return jpaRepository.findByProductIdOrderByEvaluatedAtDesc(productId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ComplianceReport> findLatestByProductIdAndTarget(UUID productId, String targetLocale, String targetChannel) {
        if (productId == null) return Optional.empty();
        String loc = targetLocale != null ? targetLocale.toUpperCase() : "GLOBAL";
        String ch = targetChannel != null ? targetChannel.toUpperCase() : "ALL";
        return jpaRepository
                .findFirstByProductIdAndTargetLocaleIgnoreCaseAndTargetChannelIgnoreCaseOrderByEvaluatedAtDesc(productId, loc, ch)
                .map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceReport> findAll() {
        return jpaRepository.findAllByOrderByEvaluatedAtDesc().stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void deleteByProductId(UUID productId) {
        if (productId != null) {
            jpaRepository.deleteByProductId(productId);
        }
    }

    private ComplianceReportJpaEntity toEntity(ComplianceReport report) {
        ComplianceReportJpaEntity entity = new ComplianceReportJpaEntity();
        entity.setId(report.getId());
        entity.setProductId(report.getProductId());
        entity.setProductVersion(report.getProductVersion());
        entity.setProductCode(report.getProductCode());
        entity.setTargetLocale(report.getTargetLocale());
        entity.setTargetChannel(report.getTargetChannel());
        entity.setCompletenessScore(report.getCompletenessScore());
        entity.setStatus(report.getStatus());
        entity.setViolationsJson(serializeViolations(report.getViolations()));
        entity.setTotalRulesEvaluated(report.getTotalRulesEvaluated());
        entity.setPassedRulesCount(report.getPassedRulesCount());
        entity.setBlockingViolationsCount(report.getBlockingViolationsCount());
        entity.setWarningViolationsCount(report.getWarningViolationsCount());
        entity.setInfoViolationsCount(report.getInfoViolationsCount());
        entity.setEvaluatedAt(report.getEvaluatedAt());
        return entity;
    }

    private ComplianceReport toDomain(ComplianceReportJpaEntity entity) {
        return new ComplianceReport(
                entity.getId(),
                entity.getProductId(),
                entity.getProductVersion(),
                entity.getProductCode(),
                entity.getTargetLocale(),
                entity.getTargetChannel(),
                entity.getCompletenessScore(),
                entity.getStatus(),
                deserializeViolations(entity.getViolationsJson()),
                entity.getTotalRulesEvaluated(),
                entity.getPassedRulesCount(),
                entity.getBlockingViolationsCount(),
                entity.getWarningViolationsCount(),
                entity.getInfoViolationsCount(),
                entity.getEvaluatedAt()
        );
    }

    private String serializeViolations(List<ComplianceViolation> violations) {
        try {
            List<ViolationRecord> records = violations.stream()
                    .map(v -> new ViolationRecord(v.getRuleId(), v.getMessage(), v.getSeverity()))
                    .toList();
            return objectMapper.writeValueAsString(records);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize compliance violations", e);
        }
    }

    private List<ComplianceViolation> deserializeViolations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<ViolationRecord> records = objectMapper.readValue(json, new TypeReference<>() {});
            return records.stream()
                    .map(r -> new ComplianceViolation(r.ruleId(), r.message(), r.severity()))
                    .toList();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize compliance violations", e);
        }
    }
}
