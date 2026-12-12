package com.retail.pim.compliance.infrastructure.persistence;

import com.retail.pim.compliance.infrastructure.persistence.entity.ComplianceReportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataComplianceReportRepository extends JpaRepository<ComplianceReportJpaEntity, UUID> {

    List<ComplianceReportJpaEntity> findByProductIdOrderByEvaluatedAtDesc(UUID productId);

    Optional<ComplianceReportJpaEntity> findFirstByProductIdAndTargetLocaleIgnoreCaseAndTargetChannelIgnoreCaseOrderByEvaluatedAtDesc(
            UUID productId, String targetLocale, String targetChannel);

    List<ComplianceReportJpaEntity> findAllByOrderByEvaluatedAtDesc();

    void deleteByProductId(UUID productId);
}
