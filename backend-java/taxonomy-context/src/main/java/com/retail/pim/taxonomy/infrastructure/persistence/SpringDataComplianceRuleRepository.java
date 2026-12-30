package com.retail.pim.taxonomy.infrastructure.persistence;

import com.retail.pim.taxonomy.infrastructure.persistence.entity.ComplianceRuleJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpringDataComplianceRuleRepository extends JpaRepository<ComplianceRuleJpaEntity, String> {

    List<ComplianceRuleJpaEntity> findAllByOrderByPriorityAsc();

    List<ComplianceRuleJpaEntity> findByActiveTrueOrderByPriorityAsc();
}
