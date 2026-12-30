package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.OutboxReconciliationSweeper;
import com.retail.pim.syndication.application.services.AmazonFeedProcessingReportParser;
import com.retail.pim.compliance.domain.repository.ComplianceReportRepository;
import com.retail.pim.compliance.infrastructure.persistence.PostgresComplianceReportRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import com.retail.pim.taxonomy.infrastructure.persistence.PostgresComplianceRuleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(classes = PimTestConfiguration.class)
@ActiveProfiles("standalone")
class PimApplicationContextTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private OutboxReconciliationSweeper outboxReconciliationSweeper;

    @Autowired
    private ComplianceReportRepository complianceReportRepository;

    @Autowired
    private ComplianceRuleRepository complianceRuleRepository;

    @Test
    @DisplayName("Full test context should boot cleanly under standalone H2 profile and wire all primary beans")
    void contextLoadsUnderStandaloneProfile() {
        assertNotNull(applicationContext);
        assertEquals(1, applicationContext.getBeansOfType(AmazonFeedProcessingReportParser.class).size());
        assertInstanceOf(PostgresComplianceReportRepository.class, complianceReportRepository);
        assertInstanceOf(PostgresComplianceRuleRepository.class, complianceRuleRepository);
        assertEquals(5, complianceRuleRepository.findAll().size());
        assertEquals(0, outboxReconciliationSweeper.sweep());
    }
}
