package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.commands.PublishProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.service.SkuActivationEvidence;
import com.retail.pim.catalog.presentation.ProductEnrichmentController;
import com.retail.pim.shared.exceptions.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CatalogSkuAuthoringIT {

    @Test
    void activatesReviewedSkuOnlyWithExactTrustedEvidence() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            var evidence = new HashMap<SkuActivationEvidence.Target, SkuActivationEvidence.Assessment>();
            try (var application = database.startApplication(context -> context.getBeanFactory().registerSingleton(
                    "skuActivationFixture", (SkuActivationEvidence) target -> Optional.ofNullable(evidence.get(target))))) {
                var products = application.getBean(ProductRepository.class);
                var lifecycle = application.getBean(ProductLifecycleService.class);
                var http = MockMvcBuilders.standaloneSetup(new ProductEnrichmentController(lifecycle)).build();
                var fixture = products.save(ProductFamily.createDraft("AUTHORING", "Course fixture", null, null, Map.of()));
                var id = fixture.getId();
                var root = "/api/v1/catalog/products/{id}/variants";

                http.perform(post(root, id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"LAB-BOTTLE","name":"Bottle",
                         "length":4,"width":4,"height":10,"weight":1,"gtin":"01234567890123",
                         "digitalAssets":[{"url":"https://example.invalid/bottle.png","type":"IMAGE","isPrimaryImage":true}]}
                        """)).andExpect(status().isCreated())
                        .andExpect(jsonPath("$.variants[0].lifecycleState").value("SKU_DRAFT"));

                var draft = products.findById(id).orElseThrow().getVariantBySku("LAB-BOTTLE");
                assertThat(draft.getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_DRAFT);
                assertThat(draft.isActive()).isFalse();
                assertThat(draft.getPrice()).isNull();
                assertThat(draft.getCurrency()).isNull();
                assertThat(draft.getDimensions().getWeight()).isEqualByComparingTo("1");

                http.perform(post(root, id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"OBSERVED-SKU","name":"Observed","price":15.25,"currency":"vnd"}
                        """)).andExpect(status().isCreated());
                var observed = products.findById(id).orElseThrow().getVariantBySku("OBSERVED-SKU");
                assertThat(observed.getPrice()).isEqualByComparingTo("15.25");
                assertThat(observed.getCurrency()).isEqualTo("VND");
                assertThat(observed.getDimensions()).isNull();

                http.perform(post(root, id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"sku":"INCOMPLETE-OBSERVATION","name":"Incomplete","price":15.25}
                        """)).andExpect(status().isUnprocessableEntity());

                http.perform(post(root + "/{sku}/submit", id, "missing")).andExpect(status().isNotFound());
                http.perform(post(root + "/{sku}/submit", id, "lab-bottle"))
                        .andExpect(status().isUnprocessableEntity());
                assertThat(products.findById(id).orElseThrow().getVariantBySku("LAB-BOTTLE").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_DRAFT);

                application.getBean(JdbcTemplate.class).update("""
                        INSERT INTO catalog.financial_attribute_history
                          (sku, uom_tier, length_cm, width_cm, height_cm, gross_weight_kg,
                           tax_band, customs_hsn_code, effective_from)
                        VALUES ('LAB-BOTTLE', 'EACH', 4, 4, 10, 1, 'DEMO', '1234', NOW() + INTERVAL '1 day')
                        """);
                http.perform(post(root + "/{sku}/submit", id, "lab-bottle"))
                        .andExpect(status().isUnprocessableEntity());
                application.getBean(JdbcTemplate.class).update(
                        "UPDATE catalog.product_variant SET gtin = ? WHERE sku = ?", "012345678905", "LAB-BOTTLE");
                http.perform(post(root + "/{sku}/submit", id, "lab-bottle"))
                        .andExpect(status().isUnprocessableEntity());
                application.getBean(JdbcTemplate.class).update("""
                        UPDATE catalog.financial_attribute_history SET effective_from = NOW() - INTERVAL '1 day'
                        WHERE sku = 'LAB-BOTTLE' AND uom_tier = 'EACH'
                        """);
                http.perform(post(root + "/{sku}/submit", id, "lab-bottle"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.variants[0].lifecycleState").value("SKU_IN_REVIEW"));
                http.perform(post(root + "/{sku}/submit", id, "lab-bottle"))
                        .andExpect(status().isUnprocessableEntity());

                var working = products.findById(id).orElseThrow();
                var reviewed = working.getVariantBySku("LAB-BOTTLE");
                assertThat(reviewed.getLifecycleState()).isEqualTo(VariantLifecycleState.SKU_IN_REVIEW);
                assertThat(reviewed.isActive()).isFalse();
                assertThat(working.resolveHeroVariant(null)).isEmpty();
                lifecycle.enrichProduct(id, Map.of("vi", "Synthetic fixture"), Map.of());
                var approved = lifecycle.approveProduct(id);
                var command = new PublishProductCommand(id, "vi-VN", "WEB", "fixture-publisher");
                var assetId = approved.getVariantBySku("LAB-BOTTLE").getDigitalAssets().get(0).getId();
                var exact = new SkuActivationEvidence.Target(id, reviewed.getId(), approved.getVersion(),
                        approved.getRevisionNumber(), command.targetLocale(), command.targetChannel());
                var stale = new SkuActivationEvidence.Target(id, reviewed.getId(), approved.getVersion() - 1,
                        approved.getRevisionNumber(), command.targetLocale(), command.targetChannel());
                var otherChannel = new SkuActivationEvidence.Target(id, reviewed.getId(), approved.getVersion(),
                        approved.getRevisionNumber(), command.targetLocale(), "OTHER");
                evidence.put(stale, new SkuActivationEvidence.Assessment(95, false, assetId));
                evidence.put(otherChannel, new SkuActivationEvidence.Assessment(95, false, assetId));
                assertThatThrownBy(() -> lifecycle.publishProduct(command)).isInstanceOf(DomainException.class);

                for (var invalid : List.of(new SkuActivationEvidence.Assessment(84.9, false, assetId),
                        new SkuActivationEvidence.Assessment(99, true, assetId),
                        new SkuActivationEvidence.Assessment(99, false, UUID.randomUUID()))) {
                    evidence.put(exact, invalid);
                    assertThatThrownBy(() -> lifecycle.publishProduct(command)).isInstanceOf(DomainException.class);
                }
                var unchanged = products.findById(id).orElseThrow();
                assertThat(unchanged.getPublishedSnapshot()).isNull();
                assertThat(unchanged.getVariantBySku("LAB-BOTTLE").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_IN_REVIEW);

                evidence.put(exact, new SkuActivationEvidence.Assessment(85, false, assetId));
                var published = lifecycle.publishProduct(command);
                assertThat(published.getVariantBySku("LAB-BOTTLE").getLifecycleState())
                        .isEqualTo(VariantLifecycleState.SKU_ACTIVE);
                assertThat(published.getPublishedSnapshot()).containsEntry("publishedSkus", List.of("LAB-BOTTLE"));
                assertThat(published.getVariantBySku("OBSERVED-SKU").getPrice()).isEqualByComparingTo("15.25");
                assertThat(application.getBean(JdbcTemplate.class).queryForObject(
                        "SELECT count(*) FROM catalog.outbox_event WHERE aggregate_id = ? AND event_type = 'ProductPublished'",
                        Long.class, id)).isEqualTo(1L);
            }
        }
    }
}
