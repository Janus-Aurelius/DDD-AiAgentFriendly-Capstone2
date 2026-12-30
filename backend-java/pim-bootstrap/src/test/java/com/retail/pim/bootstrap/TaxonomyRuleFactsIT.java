package com.retail.pim.bootstrap;

import com.retail.pim.compliance.application.services.ComplianceEngine;
import com.retail.pim.compliance.domain.repository.ComplianceReportRepository;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts.Rule;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts.Severity;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TaxonomyRuleFactsIT {

    @Test
    void publishedFactsPreserveScopedRulesAndPersistedDecisions() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var categories = application.getBean(CategoryRepository.class);
                var rules = application.getBean(ComplianceRuleRepository.class);
                rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
                var facts = application.getBean(TaxonomyRuleFacts.class);
                var parent = categories.save(CategoryNode.createRoot("PARITY-PARENT", "Parent", ""));
                var child = categories.save(CategoryNode.createChild("PARITY-CHILD", "Child", "", parent.getId(), 0));
                rules.save(rule("PARITY-ANCESTOR", 20, RuleSeverity.BLOCKING, "PARITY-PARENT", "ONLINE", true, null));
                rules.save(rule("PARITY-LEAF", 10, RuleSeverity.WARNING, "PARITY-CHILD", "ONLINE", true, null));
                rules.save(rule("PARITY-WRONG-CHANNEL", 1, RuleSeverity.BLOCKING, "PARITY-CHILD", "STORE", true, null));
                rules.save(rule("PARITY-INACTIVE", 2, RuleSeverity.BLOCKING, "PARITY-CHILD", "ONLINE", false, null));
                rules.save(rule("PARITY-FUTURE", 3, RuleSeverity.BLOCKING, "PARITY-CHILD", "ONLINE", true,
                        Instant.now().plusSeconds(3600)));

                var legacyPath = categories.findAncestors(child.getId()).stream().map(CategoryNode::getCode).toList();
                assertThat(facts.categoryPath(child.getId())).containsExactlyElementsOf(legacyPath);
                assertThat(facts.categoryPath(UUID.randomUUID())).isEmpty();
                var legacyRules = rules.findApplicableRules(legacyPath, List.of("VN"), "ONLINE");
                var scopedRules = facts.applicableRules(legacyPath, "VN", "ONLINE");
                assertThat(scopedRules).extracting(Rule::id)
                        .containsExactly("PARITY-LEAF", "PARITY-ANCESTOR")
                        .containsExactlyElementsOf(legacyRules.stream().map(ComplianceRule::getRuleId).toList());
                assertThat(facts.applicableRules(legacyPath, "EU", "ONLINE")).isEmpty();

                var productId = UUID.randomUUID();
                var engine = application.getBean(ComplianceEngine.class);
                var report = engine.evaluateProduct(productId, 7L, child.getId(), null, Map.of(), List.of("vn"), "online")
                        .get(0);
                assertThat(report.getProductVersion()).isEqualTo(7L);
                assertThat(report.getTotalRulesEvaluated()).isEqualTo(2);
                assertThat(report.isPublishable()).isFalse();
                assertThat(report.getViolations()).map(v -> v.getSeverity())
                        .containsExactly(Severity.WARNING, Severity.BLOCKING);
                var stored = application.getBean(ComplianceReportRepository.class)
                        .findLatestByProductIdAndTarget(productId, "VN", "ONLINE").orElseThrow();
                assertThat(stored.getViolations()).containsExactlyElementsOf(report.getViolations());
            }
        }
    }

    private static ComplianceRule rule(String id, int priority, RuleSeverity severity, String category,
                                       String channel, boolean active, Instant effectiveFrom) {
        return new ComplianceRule(id, id, null, priority, severity,
                RuleScope.of(List.of(category), List.of("VN"), List.of(channel)),
                "attributes['required_label'] != null", id, active, effectiveFrom, null);
    }
}
