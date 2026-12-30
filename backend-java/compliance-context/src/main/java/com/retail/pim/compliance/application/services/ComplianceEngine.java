package com.retail.pim.compliance.application.services;

import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Outcome;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Request;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.compliance.domain.events.ComplianceEvaluatedEvent;
import com.retail.pim.compliance.domain.model.ComplianceReport;
import com.retail.pim.compliance.domain.model.ComplianceViolation;
import com.retail.pim.compliance.domain.repository.ComplianceReportRepository;
import com.retail.pim.compliance.domain.service.RuleEvaluator;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Compliance evaluation orchestrator.
 * Orchestrates additive rule stacking across category hierarchies (closure table ancestors),
 * sandboxed rule evaluation, severity-aware completeness scoring, and report generation.
 */
@Service
public class ComplianceEngine {

    private static final Logger log = LoggerFactory.getLogger(ComplianceEngine.class);

    private static final List<String> DEFAULT_TARGET_LOCALES = List.of("US", "EU");
    private static final String DEFAULT_CHANNEL = "ALL";

    private final TaxonomyRuleFacts taxonomy;
    private final RuleEvaluator ruleEvaluator;
    private final ComplianceReportRepository reportRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ComplianceEngine(TaxonomyRuleFacts taxonomy,
                            RuleEvaluator ruleEvaluator,
                            ComplianceReportRepository reportRepository,
                            @Autowired(required = false) ApplicationEventPublisher eventPublisher) {
        this.taxonomy = taxonomy;
        this.ruleEvaluator = ruleEvaluator;
        this.reportRepository = reportRepository;
        this.eventPublisher = eventPublisher;
    }

    public List<ComplianceReport> evaluateProduct(UUID productId, Long productVersion, UUID categoryId,
                                                  Map<String, AttributeValue> attributes) {
        return evaluateProduct(productId, productVersion, categoryId, null, attributes, DEFAULT_TARGET_LOCALES, DEFAULT_CHANNEL);
    }

    public List<ComplianceReport> evaluateProduct(UUID productId, UUID categoryId,
                                                  Map<String, AttributeValue> attributes) {
        return evaluateProduct(productId, 0L, categoryId, null, attributes, DEFAULT_TARGET_LOCALES, DEFAULT_CHANNEL);
    }

    /**
     * Full compliance evaluation across explicitly specified scopes and category ancestor hierarchy.
     */
    public List<ComplianceReport> evaluateProduct(UUID productId,
                                                  Long productVersion,
                                                  UUID categoryId,
                                                  String explicitCategoryCode,
                                                  Map<String, AttributeValue> attributes,
                                                  List<String> targetLocales,
                                                  String targetChannel) {
        if (productId == null) {
            throw new IllegalArgumentException("productId cannot be null");
        }

        Map<String, AttributeValue> safeAttrs = attributes != null ? attributes : Collections.emptyMap();
        List<String> categoryHierarchy = resolveCategoryHierarchy(categoryId, explicitCategoryCode, safeAttrs);
        List<String> locales = (targetLocales != null && !targetLocales.isEmpty()) ? targetLocales : DEFAULT_TARGET_LOCALES;
        String channel = (targetChannel != null && !targetChannel.isBlank()) ? targetChannel.trim().toUpperCase() : DEFAULT_CHANNEL;

        log.info("ComplianceEngine: Evaluating product [{}] (v{}) for categories {} across locales {} and channel [{}]",
                productId, productVersion, categoryHierarchy, locales, channel);

        List<ComplianceReport> generatedReports = new ArrayList<>();

        for (String locale : locales) {
            String normLocale = locale.trim().toUpperCase();

            var applicableRules = taxonomy.applicableRules(categoryHierarchy, normLocale, channel);

            log.debug("Found {} applicable rules for product [{}] in locale [{}]",
                    applicableRules.size(), productId, normLocale);

            // 4. Iterate rules and evaluate expression against product attributes
            List<ComplianceViolation> violations = new ArrayList<>();
            for (var rule : applicableRules) {
                boolean passed = ruleEvaluator.evaluate(rule.expression(), safeAttrs);
                if (!passed) {
                    violations.add(new ComplianceViolation(
                            rule.id(),
                            rule.violationMessage(),
                            rule.severity()
                    ));
                    log.debug("Rule [{}] ({}) failed for product [{}]: {}",
                            rule.id(), rule.severity(), productId, rule.violationMessage());
                }
            }

            // 5. Generate ComplianceReport with severity-weighted completeness score
            ComplianceReport report = ComplianceReport.create(
                    productId,
                    productVersion,
                    null,
                    normLocale,
                    channel,
                    applicableRules.size(),
                    violations
            );

            // 6. Persist the report
            reportRepository.save(report);
            generatedReports.add(report);

            log.info("ComplianceReport generated for product [{}] (locale: {}): score = {}%, status = {}, isPublishable = {}, blocking = {}",
                    productId, normLocale, report.getCompletenessScore(), report.getStatus(), report.isPublishable(), report.getBlockingViolationsCount());

            // 7. Publish domain event
            if (eventPublisher != null) {
                eventPublisher.publishEvent(new ComplianceEvaluatedEvent(
                        report.getId(),
                        productId,
                        productVersion,
                        normLocale,
                        channel,
                        report.getCompletenessScore(),
                        report.getStatus(),
                        report.isPublishable(),
                        report.getBlockingViolationsCount(),
                        report.getWarningViolationsCount(),
                        violations
                ));
            }
        }

        return generatedReports;
    }

    public record RuleResult(String ruleId, TaxonomyRuleFacts.Severity severity, RuleEvaluator.Result result) {}

    public record Assessment(Outcome outcome, List<RuleResult> rules, List<TaxonomyRuleFacts.Rule> policy) {}

    /** Fresh evaluation for authorization. Legacy diagnostic reports are never consulted. */
    public Assessment assessScoped(Request request) {
        var categories = taxonomy.categoryPath(request.categoryId());
        if (categories.isEmpty()) {
            return new Assessment(Outcome.UNAVAILABLE, List.of(), List.of());
        }
        var rules = taxonomy.applicableRules(categories, request.market(), request.channel());
        var results = rules.stream().map(rule -> new RuleResult(rule.id(), rule.severity(),
                ruleEvaluator.evaluateGuarded(rule.expression(), request.attributes()))).toList();
        if (results.isEmpty() || results.stream().anyMatch(rule -> rule.result() == RuleEvaluator.Result.UNAVAILABLE)) {
            return new Assessment(Outcome.UNAVAILABLE, results, rules);
        }
        boolean blocked = results.stream().anyMatch(rule -> rule.severity() == TaxonomyRuleFacts.Severity.BLOCKING
                && rule.result() == RuleEvaluator.Result.FAIL);
        return new Assessment(blocked ? Outcome.BLOCKED : Outcome.PASS, results, rules);
    }

    private List<String> resolveCategoryHierarchy(UUID categoryId, String explicitCategoryCode, Map<String, AttributeValue> attributes) {
        List<String> hierarchy = new ArrayList<>();

        if (categoryId != null) {
            try {
                for (String code : taxonomy.categoryPath(categoryId)) {
                    hierarchy.add(code.toLowerCase());
                }
            } catch (Exception e) {
                log.debug("Failed to resolve closure table ancestors for category ID [{}]: {}", categoryId, e.getMessage());
            }
        }

        if (explicitCategoryCode != null && !explicitCategoryCode.isBlank()) {
            String norm = explicitCategoryCode.trim().toLowerCase();
            if (!hierarchy.contains(norm)) {
                hierarchy.add(norm);
            }
        }

        // Also check dynamic product attributes for declared category / family_type metadata
        if (attributes != null) {
            List<String> attrKeys = List.of("category", "category_code", "family_type");
            for (String key : attrKeys) {
                AttributeValue val = attributes.get(key);
                if (val != null && !val.asString().isBlank()) {
                    String norm = val.asString().trim().toLowerCase();
                    if (!hierarchy.contains(norm)) {
                        hierarchy.add(norm);
                    }
                }
            }
        }

        if (hierarchy.isEmpty()) {
            hierarchy.add(categoryId != null ? categoryId.toString() : "general");
        }

        return Collections.unmodifiableList(hierarchy);
    }
}
