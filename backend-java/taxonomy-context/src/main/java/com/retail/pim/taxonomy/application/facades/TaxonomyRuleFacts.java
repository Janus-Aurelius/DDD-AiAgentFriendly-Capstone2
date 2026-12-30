package com.retail.pim.taxonomy.application.facades;

import java.util.List;
import java.util.UUID;

/** Read-only Taxonomy facts for the existing scoped Compliance evaluator. */
public interface TaxonomyRuleFacts {

    List<String> categoryPath(UUID categoryId);

    List<Rule> applicableRules(List<String> categoryCodes, String locale, String channel);

    record Rule(String id, int priority, Severity severity, String expression, String violationMessage) {}

    enum Severity {
        BLOCKING, WARNING, INFO

    }
}
