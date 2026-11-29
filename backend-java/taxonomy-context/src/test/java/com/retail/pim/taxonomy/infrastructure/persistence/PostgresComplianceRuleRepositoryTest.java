package com.retail.pim.taxonomy.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.infrastructure.persistence.entity.ComplianceRuleJpaEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresComplianceRuleRepositoryTest {

    private SpringDataComplianceRuleRepository jpaRepository;
    private PostgresComplianceRuleRepository repository;

    @BeforeEach
    void setUp() {
        jpaRepository = mock(SpringDataComplianceRuleRepository.class);
        repository = new PostgresComplianceRuleRepository(jpaRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("save and findById should round-trip ComplianceRule with RuleScope")
    void shouldSaveAndFindById() {
        ComplianceRule rule = new ComplianceRule(
                "RULE_TEST_EU",
                "Test Rule",
                "Desc",
                10,
                RuleSeverity.BLOCKING,
                RuleScope.of(List.of("electronics"), List.of("EU"), List.of("AMAZON")),
                "attributes['voltage'] != null",
                "Voltage required",
                true
        );

        when(jpaRepository.save(any(ComplianceRuleJpaEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        repository.save(rule);

        ArgumentCaptor<ComplianceRuleJpaEntity> captor = ArgumentCaptor.forClass(ComplianceRuleJpaEntity.class);
        verify(jpaRepository).save(captor.capture());

        when(jpaRepository.findById("RULE_TEST_EU")).thenReturn(Optional.of(captor.getValue()));

        Optional<ComplianceRule> found = repository.findById("rule_test_eu");
        assertTrue(found.isPresent());
        assertEquals("RULE_TEST_EU", found.get().getRuleId());
        assertEquals(RuleSeverity.BLOCKING, found.get().getSeverity());
        assertEquals(List.of("electronics"), found.get().getScopes().getCategories());
        assertEquals(List.of("EU"), found.get().getScopes().getLocales());
        assertEquals(List.of("AMAZON"), found.get().getScopes().getChannels());
    }
}
