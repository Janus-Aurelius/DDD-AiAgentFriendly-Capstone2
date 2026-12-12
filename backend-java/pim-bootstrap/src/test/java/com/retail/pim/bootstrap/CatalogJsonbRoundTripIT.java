package com.retail.pim.bootstrap;

import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogJsonbRoundTripIT {

    @Test
    void restoresTypedAttributesLegacyMasksAndSkuMetadata() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var repository = application.getBean(ProductRepository.class);
                var jdbc = application.getBean(JdbcTemplate.class);
                var weight = new BigDecimal("123.4567890123456789");
                var family = ProductFamily.createDraft("JSONB-FAMILY", "Fixture family", null, null, Map.of(
                        "weight", AttributeValue.ofNumber(weight, "kg"), "label", AttributeValue.ofString("042"),
                        "enabled", AttributeValue.ofBoolean(false)));
                family.setLocalizedDescription("en", "Fixture description");
                var dimensions = new Dimensions(BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, weight, "cm");
                var asset = DigitalAsset.primaryImage("https://example.invalid/fixture.png");
                var variant = new Variant(UUID.randomUUID(), "JSONB-SKU", "Fixture variant", BigDecimal.ONE, "USD",
                        dimensions, Map.of("packed", AttributeValue.ofBoolean(true)), List.of(asset), true);
                var embargo = Instant.parse("2030-01-01T00:00:00Z");
                var streetDate = embargo.plusSeconds(3600);
                variant.setEmbargoUntil(embargo);
                variant.setStreetDate(streetDate);
                variant.setBestseller(true);
                variant.setDisplayPriority(42);
                variant.setPublishedVersion(7);
                variant.setGtin("01234567890123");
                variant.setFulfillmentMode("STANDARD");
                family.addVariant(variant);
                family.addVariant(new Variant(UUID.randomUUID(), "EMPTY-SKU", "Empty variant", BigDecimal.ZERO, "USD",
                        null, Map.of(), List.of(), false));
                repository.save(family);

                jdbc.update("""
                        UPDATE catalog.product_variant
                        SET market_compliance_map = '{"US_CA":"COMPLIANT","US_TX":"ACTIVE","us_ny":"SAFETY_RESTRICTION"}',
                            channel_status_map = '{"WEB":"HIDDEN"}', active_suspension_reasons = '["QUALITY"]',
                            suspended_components = '{"PART-01":true}'
                        WHERE id = ?
                        """, variant.getId());

                var loaded = repository.findById(family.getId()).orElseThrow();
                assertThat(loaded.getAttributes()).isEqualTo(family.getAttributes());
                assertThat(loaded.getLocalizedDescriptions()).containsEntry("en", "Fixture description");
                var sku = loaded.getVariantBySku("JSONB-SKU");
                assertThat(sku.getId()).isEqualTo(variant.getId());
                assertThat(sku.getAttributes()).isEqualTo(variant.getAttributes());
                assertThat(sku.getDimensions()).isEqualTo(dimensions);
                assertThat(sku.getDigitalAssets()).containsExactly(asset);
                assertThat(sku.getActiveSuspensionReasons()).containsExactly("QUALITY");
                assertThat(sku.getSuspendedComponents()).containsExactly("PART-01");
                assertThat(sku.getChannelStatusMap()).containsEntry("WEB", "HIDDEN");
                assertThat(sku.getEmbargoUntil()).isEqualTo(embargo);
                assertThat(sku.getStreetDate()).isEqualTo(streetDate);
                assertThat(sku.isBestseller()).isTrue();
                assertThat(sku.getDisplayPriority()).isEqualTo(42);
                assertThat(sku.getPublishedVersion()).isEqualTo(7);
                assertThat(sku.getGtin()).isEqualTo("01234567890123");
                assertThat(sku.getFulfillmentMode()).isEqualTo("STANDARD");
                assertThat(loaded.resolveHeroVariant("US_CA")).contains(sku);
                assertThat(loaded.resolveHeroVariant("US_TX")).contains(sku);
                assertThat(loaded.resolveHeroVariant("US_NY")).isEmpty();
                var empty = loaded.getVariantBySku("EMPTY-SKU");
                assertThat(empty.getAttributes()).isEmpty();
                assertThat(empty.getDigitalAssets()).isEmpty();
                assertThat(empty.getMarketComplianceMap()).isEmpty();
                assertThat(empty.getActiveSuspensionReasons()).isEmpty();
                assertThat(empty.getDimensions()).isNull();

                sku.setName("Edited fixture variant");
                repository.save(loaded);
                var reloaded = repository.findById(family.getId()).orElseThrow();
                assertThat(reloaded.getCreatedAt()).isEqualTo(loaded.getCreatedAt());
                assertThat(reloaded.getVariantBySku("JSONB-SKU").getCreatedAt()).isEqualTo(sku.getCreatedAt());
                assertThat(reloaded.getVariantBySku("JSONB-SKU").getName()).isEqualTo("Edited fixture variant");
                assertThat(reloaded.getVariantBySku("JSONB-SKU").getMarketComplianceMap())
                        .containsEntry("US_CA", "COMPLIANT");
                assertThat(jdbc.queryForObject("""
                        SELECT jsonb_typeof(attributes) || '/' || jsonb_typeof(digital_assets)
                        FROM catalog.product_variant WHERE id = ?
                        """, String.class, variant.getId())).isEqualTo("object/array");
            }
        }
    }

    @Test
    void malformedStoredValuesFailRestorationAndLeaveSourceIntact() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var application = database.startApplication()) {
                var repository = application.getBean(ProductRepository.class);
                var jdbc = application.getBean(JdbcTemplate.class);
                var family = ProductFamily.createDraft("MALFORMED-FAMILY", "Fixture family", null, null, Map.of());
                var variant = new Variant(UUID.randomUUID(), "MALFORMED-SKU", "Fixture variant", BigDecimal.ONE, "USD",
                        null, Map.of(), List.of(), true);
                family.addVariant(variant);
                repository.save(family);

                jdbc.update("UPDATE catalog.product_variant SET market_compliance_map = '{\"US_CA\":\"FUTURE_LABEL\"}' WHERE id = ?",
                        variant.getId());
                assertThatThrownBy(() -> repository.findById(family.getId()))
                        .hasStackTraceContaining("Ambiguous stored market mask");
                assertThat(jdbc.queryForObject("SELECT market_compliance_map->>'US_CA' FROM catalog.product_variant WHERE id = ?",
                        String.class, variant.getId())).isEqualTo("FUTURE_LABEL");

                jdbc.update("UPDATE catalog.product_variant SET market_compliance_map = '{\"US_CA\":true}' WHERE id = ?", variant.getId());
                assertThatThrownBy(() -> repository.findById(family.getId()))
                        .hasStackTraceContaining("Stored status maps must contain nonblank keys and text values");
                assertThat(jdbc.queryForObject("SELECT market_compliance_map = '{\"US_CA\":true}' FROM catalog.product_variant WHERE id = ?",
                        Boolean.class, variant.getId())).isTrue();

                jdbc.update("UPDATE catalog.product_variant SET market_compliance_map = '{}', active_suspension_reasons = '{\"QUALITY\":false}' WHERE id = ?",
                        variant.getId());
                assertThatThrownBy(() -> repository.findById(family.getId()))
                        .hasStackTraceContaining("Stored set objects must map nonblank keys to true");
                assertThat(jdbc.queryForObject("SELECT active_suspension_reasons = '{\"QUALITY\":false}' FROM catalog.product_variant WHERE id = ?",
                        Boolean.class, variant.getId())).isTrue();

                jdbc.update("UPDATE catalog.product_variant SET active_suspension_reasons = '{}', attributes = '{\"enabled\":{\"type\":\"BOOLEAN\",\"value\":1}}' WHERE id = ?",
                        variant.getId());
                assertThatThrownBy(() -> repository.findById(family.getId()))
                        .hasStackTraceContaining("Invalid BOOLEAN value for stored attribute 'enabled'");
            }
        }
    }
}
