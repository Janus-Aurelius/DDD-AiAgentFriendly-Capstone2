package com.retail.pim.taxonomy.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import com.retail.pim.taxonomy.infrastructure.persistence.entity.ComplianceRuleJpaEntity;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL / JPA implementation of ComplianceRuleRepository.
 * Seeds default governance rules if the table is empty on startup.
 */
@Repository
@Primary
public class PostgresComplianceRuleRepository implements ComplianceRuleRepository {

    private final SpringDataComplianceRuleRepository jpaRepository;
    private final ObjectMapper objectMapper;

    public PostgresComplianceRuleRepository(SpringDataComplianceRuleRepository jpaRepository,
                                            ObjectMapper objectMapper) {
        this.jpaRepository = jpaRepository;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    @Transactional
    public void seedDefaultRulesIfEmpty() {
        if (jpaRepository.count() > 0) {
            return;
        }
        save(new ComplianceRule(
                "RULE_ELEC_VOLTAGE_EU",
                "European Electronics Voltage Rating",
                "European electronics must specify a 230V voltage rating",
                10,
                RuleSeverity.BLOCKING,
                RuleScope.of(List.of("electronics", "appliances"), List.of("EU", "UK", "FR"), List.of("ALL")),
                "attributes['voltage'] != null && attributes['voltage'].value == '230V'",
                "European electronics must specify a 230V voltage rating.",
                true
        ));
        save(new ComplianceRule(
                "RULE_ELEC_ENERGY_RATING",
                "Certified Energy Rating",
                "Electronics products must specify a certified energy rating",
                20,
                RuleSeverity.BLOCKING,
                RuleScope.of(List.of("electronics", "appliances"), List.of("EU", "US"), List.of("ALL")),
                "attributes['energy_rating'] != null && !attributes['energy_rating'].asString().isBlank()",
                "Electronics products require a certified 'energy_rating' attribute before syndication.",
                true
        ));
        save(new ComplianceRule(
                "RULE_ELEC_CE_CERT",
                "CE Conformity Marking",
                "European electronics must be CE certified",
                30,
                RuleSeverity.BLOCKING,
                RuleScope.of(List.of("electronics"), List.of("EU", "FR", "DE"), List.of("ALL")),
                "attributes['ce_certified'] != null && attributes['ce_certified'].asBoolean() == true",
                "CE safety certification is required for European electronics.",
                true
        ));
        save(new ComplianceRule(
                "RULE_FCC_CERT_US",
                "US FCC Compliance",
                "US electronics require an FCC ID",
                25,
                RuleSeverity.BLOCKING,
                RuleScope.of(List.of("electronics"), List.of("US"), List.of("ALL")),
                "attributes['fcc_id'] != null && !attributes['fcc_id'].asString().isBlank()",
                "US electronics require an FCC ID attribute.",
                true
        ));
        save(new ComplianceRule(
                "RULE_DESC_QUALITY",
                "Merchandising Quality Standard",
                "Detailed marketing description recommended for marketplace conversion",
                50,
                RuleSeverity.WARNING,
                RuleScope.of(List.of("ALL"), List.of("ALL"), List.of("ALL")),
                "attributes['description_quality'] != null && attributes['description_quality'].asString() == 'HIGH'",
                "Product description quality is recommended to be HIGH for optimal SEO conversion.",
                true
        ));
    }

    @Override
    @Transactional
    public ComplianceRule save(ComplianceRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("ComplianceRule cannot be null");
        }
        ComplianceRuleJpaEntity saved = jpaRepository.save(toEntity(rule));
        return toDomain(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ComplianceRule> findById(String ruleId) {
        if (ruleId == null) return Optional.empty();
        return jpaRepository.findById(ruleId.trim().toUpperCase()).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceRule> findAll() {
        return jpaRepository.findAllByOrderByPriorityAsc().stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ComplianceRule> findApplicableRules(List<String> categoryHierarchy, List<String> locales, String channel) {
        return jpaRepository.findByActiveTrueOrderByPriorityAsc().stream()
                .map(this::toDomain)
                .filter(r -> r.matchesHierarchy(categoryHierarchy, locales, channel))
                .toList();
    }

    @Override
    @Transactional
    public void deleteById(String ruleId) {
        if (ruleId != null) {
            jpaRepository.deleteById(ruleId.trim().toUpperCase());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(String ruleId) {
        return ruleId != null && jpaRepository.existsById(ruleId.trim().toUpperCase());
    }

    private ComplianceRuleJpaEntity toEntity(ComplianceRule rule) {
        ComplianceRuleJpaEntity entity = new ComplianceRuleJpaEntity();
        entity.setRuleId(rule.getRuleId());
        entity.setName(rule.getName());
        entity.setDescription(rule.getDescription());
        entity.setPriority(rule.getPriority());
        entity.setSeverity(rule.getSeverity());
        entity.setCategoriesJson(serializeList(rule.getScopes().getCategories()));
        entity.setLocalesJson(serializeList(rule.getScopes().getLocales()));
        entity.setChannelsJson(serializeList(rule.getScopes().getChannels()));
        entity.setExpression(rule.getExpression());
        entity.setErrorMessage(rule.getErrorMessage());
        entity.setActive(rule.isActive());
        entity.setEffectiveFrom(rule.getEffectiveFrom());
        entity.setEffectiveTo(rule.getEffectiveTo());
        entity.setCreatedAt(rule.getCreatedAt() != null ? rule.getCreatedAt() : Instant.now());
        entity.setUpdatedAt(rule.getUpdatedAt() != null ? rule.getUpdatedAt() : Instant.now());
        return entity;
    }

    private ComplianceRule toDomain(ComplianceRuleJpaEntity entity) {
        RuleScope scope = RuleScope.of(
                deserializeList(entity.getCategoriesJson()),
                deserializeList(entity.getLocalesJson()),
                deserializeList(entity.getChannelsJson())
        );
        return new ComplianceRule(
                entity.getRuleId(),
                entity.getName(),
                entity.getDescription(),
                entity.getPriority(),
                entity.getSeverity(),
                scope,
                entity.getExpression(),
                entity.getErrorMessage(),
                entity.isActive(),
                entity.getEffectiveFrom(),
                entity.getEffectiveTo()
        );
    }

    private String serializeList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values != null ? values : List.of("ALL"));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize rule scope list", e);
        }
    }

    private List<String> deserializeList(String json) {
        if (json == null || json.isBlank()) {
            return List.of("ALL");
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize rule scope list", e);
        }
    }
}
