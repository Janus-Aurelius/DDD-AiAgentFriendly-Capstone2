package com.retail.pim.compliance.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity mapping table `compliance.compliance_report`.
 */
@Entity
@Table(name = "compliance_report", schema = "compliance")
public class ComplianceReportJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "product_version", nullable = false)
    private Long productVersion;

    @Column(name = "product_code", length = 100)
    private String productCode;

    @Column(name = "target_locale", nullable = false, length = 20)
    private String targetLocale;

    @Column(name = "target_channel", nullable = false, length = 50)
    private String targetChannel;

    @Column(name = "completeness_score", nullable = false)
    private double completenessScore;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "violations", nullable = false, columnDefinition = "jsonb")
    private String violationsJson = "[]";

    @Column(name = "total_rules_evaluated", nullable = false)
    private int totalRulesEvaluated;

    @Column(name = "passed_rules_count", nullable = false)
    private int passedRulesCount;

    @Column(name = "blocking_violations_count", nullable = false)
    private int blockingViolationsCount;

    @Column(name = "warning_violations_count", nullable = false)
    private int warningViolationsCount;

    @Column(name = "info_violations_count", nullable = false)
    private int infoViolationsCount;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    public ComplianceReportJpaEntity() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getProductId() { return productId; }
    public void setProductId(UUID productId) { this.productId = productId; }

    public Long getProductVersion() { return productVersion; }
    public void setProductVersion(Long productVersion) { this.productVersion = productVersion; }

    public String getProductCode() { return productCode; }
    public void setProductCode(String productCode) { this.productCode = productCode; }

    public String getTargetLocale() { return targetLocale; }
    public void setTargetLocale(String targetLocale) { this.targetLocale = targetLocale; }

    public String getTargetChannel() { return targetChannel; }
    public void setTargetChannel(String targetChannel) { this.targetChannel = targetChannel; }

    public double getCompletenessScore() { return completenessScore; }
    public void setCompletenessScore(double completenessScore) { this.completenessScore = completenessScore; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getViolationsJson() { return violationsJson; }
    public void setViolationsJson(String violationsJson) { this.violationsJson = violationsJson; }

    public int getTotalRulesEvaluated() { return totalRulesEvaluated; }
    public void setTotalRulesEvaluated(int totalRulesEvaluated) { this.totalRulesEvaluated = totalRulesEvaluated; }

    public int getPassedRulesCount() { return passedRulesCount; }
    public void setPassedRulesCount(int passedRulesCount) { this.passedRulesCount = passedRulesCount; }

    public int getBlockingViolationsCount() { return blockingViolationsCount; }
    public void setBlockingViolationsCount(int blockingViolationsCount) { this.blockingViolationsCount = blockingViolationsCount; }

    public int getWarningViolationsCount() { return warningViolationsCount; }
    public void setWarningViolationsCount(int warningViolationsCount) { this.warningViolationsCount = warningViolationsCount; }

    public int getInfoViolationsCount() { return infoViolationsCount; }
    public void setInfoViolationsCount(int infoViolationsCount) { this.infoViolationsCount = infoViolationsCount; }

    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }
}
