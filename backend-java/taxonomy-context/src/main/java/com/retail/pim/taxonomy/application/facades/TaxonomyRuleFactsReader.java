package com.retail.pim.taxonomy.application.facades;

import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Component
public class TaxonomyRuleFactsReader implements TaxonomyRuleFacts {
    private final CategoryRepository categories;
    private final ComplianceRuleRepository rules;

    public TaxonomyRuleFactsReader(CategoryRepository categories, ComplianceRuleRepository rules) {
        this.categories = categories;
        this.rules = rules;
    }

    @Override
    public List<String> categoryPath(UUID categoryId) {
        var ancestors = categories.findAncestors(categoryId);
        if (ancestors.isEmpty()) {
            return categories.findById(categoryId).map(node -> List.of(node.getCode())).orElseGet(List::of);
        }
        return ancestors.stream().map(CategoryNode::getCode).toList();
    }

    @Override
    public List<Rule> applicableRules(List<String> categoryCodes, String locale, String channel) {
        return rules.findApplicableRules(categoryCodes, List.of(locale), channel).stream()
                .map(rule -> new Rule(rule.getRuleId(), rule.getPriority(),
                        Severity.valueOf(rule.getSeverity().name()), rule.getExpression(), rule.getViolationMessage()))
                .sorted(Comparator.comparingInt(Rule::priority))
                .toList();
    }
}
