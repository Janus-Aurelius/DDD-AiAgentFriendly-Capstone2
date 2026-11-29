package com.retail.pim.localization.presentation.rest;

import com.retail.pim.localization.application.commands.ApplyRegionalOverrideCommand;
import com.retail.pim.localization.application.services.RegionalCatalogService;
import com.retail.pim.localization.domain.enums.RegionalStatus;
import com.retail.pim.localization.domain.model.RegionRule;
import com.retail.pim.localization.domain.model.RegionalCatalogItem;
import com.retail.pim.localization.domain.repository.RegionalCatalogRepository;
import com.retail.pim.localization.domain.service.RegionRuleRegistry;
import com.retail.pim.localization.domain.valueobjects.TranslationBlock;
import com.retail.pim.shared.exceptions.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * REST Controller for Localization & Regional Catalog Overrides.
 */
@RestController
@RequestMapping("/api/v1/localization/items")
public class RegionalCatalogController {

    private final RegionalCatalogService catalogService;
    private final RegionalCatalogRepository repository;
    private final RegionRuleRegistry ruleRegistry;

    public RegionalCatalogController(RegionalCatalogService catalogService,
                                     RegionalCatalogRepository repository,
                                     RegionRuleRegistry ruleRegistry) {
        this.catalogService = catalogService;
        this.repository = repository;
        this.ruleRegistry = ruleRegistry;
    }

    public record RegionalItemResponse(
            UUID id,
            UUID globalProductId,
            String productCode,
            String regionCode,
            RegionalStatus status,
            Map<String, String> overrides,
            Map<String, TranslationBlock> translations
    ) {
        public static RegionalItemResponse fromDomain(RegionalCatalogItem item) {
            Map<String, String> flatOverrides = item.getOverrides().entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getRegionalValue()));
            return new RegionalItemResponse(
                    item.getId(),
                    item.getGlobalProductId(),
                    item.getProductCode(),
                    item.getRegionCode(),
                    item.getStatus(),
                    flatOverrides,
                    item.getTranslations()
            );
        }
    }

    public record ApplyOverrideRequest(
            String attributeKey,
            String globalDefaultValue,
            String regionalValue,
            String reason
    ) {}

    public record AddTranslationRequest(
            String locale,
            String localizedTitle,
            String localizedDescription,
            String safetyWarnings
    ) {}

    public record RegisterRegionRuleRequest(
            String regionCode,
            String regionName,
            Set<String> requiredLocales,
            boolean requiresSafetyWarnings,
            boolean requiresMetricUom
    ) {}

    @GetMapping("/{productId}")
    public ResponseEntity<List<RegionalItemResponse>> getRegionalItemsByProduct(@PathVariable UUID productId) {
        List<RegionalItemResponse> items = ruleRegistry.getOperationalRegionCodes().stream()
                .map(region -> repository.findByGlobalProductAndRegion(productId, region))
                .flatMap(Optional::stream)
                .map(RegionalItemResponse::fromDomain)
                .toList();
        return ResponseEntity.ok(items);
    }

    @GetMapping("/{productId}/regions/{regionCode}")
    public ResponseEntity<RegionalItemResponse> getRegionalItem(
            @PathVariable UUID productId,
            @PathVariable String regionCode) {
        RegionalCatalogItem item = repository.findByGlobalProductAndRegion(productId, regionCode)
                .orElseThrow(() -> new ResourceNotFoundException("RegionalCatalogItem", regionCode));
        return ResponseEntity.ok(RegionalItemResponse.fromDomain(item));
    }

    @PostMapping("/{productId}/regions/{regionCode}/overrides")
    public ResponseEntity<RegionalItemResponse> applyOverride(
            @PathVariable UUID productId,
            @PathVariable String regionCode,
            @RequestBody ApplyOverrideRequest request) {
        RegionalCatalogItem updated = catalogService.applyOverride(new ApplyRegionalOverrideCommand(
                productId,
                regionCode,
                request.attributeKey(),
                request.globalDefaultValue(),
                request.regionalValue(),
                request.reason()
        ));
        return ResponseEntity.ok(RegionalItemResponse.fromDomain(updated));
    }

    @PostMapping("/{productId}/regions/{regionCode}/translations")
    public ResponseEntity<RegionalItemResponse> addTranslation(
            @PathVariable UUID productId,
            @PathVariable String regionCode,
            @RequestBody AddTranslationRequest request) {
        TranslationBlock block = new TranslationBlock(
                request.locale(),
                request.localizedTitle(),
                request.localizedDescription(),
                request.safetyWarnings()
        );
        RegionalCatalogItem updated = catalogService.addTranslation(productId, regionCode, block);
        return ResponseEntity.ok(RegionalItemResponse.fromDomain(updated));
    }

    @PostMapping("/rules")
    public ResponseEntity<RegionRule> registerRegionRule(@RequestBody RegisterRegionRuleRequest request) {
        RegionRule rule = new RegionRule(
                request.regionCode(),
                request.regionName(),
                request.requiredLocales(),
                request.requiresSafetyWarnings(),
                request.requiresMetricUom()
        );
        ruleRegistry.registerRule(rule);
        return ResponseEntity.status(HttpStatus.CREATED).body(rule);
    }

    @GetMapping("/rules")
    public ResponseEntity<Collection<RegionRule>> listRegionRules() {
        return ResponseEntity.ok(ruleRegistry.getAllOperationalRules());
    }
}
