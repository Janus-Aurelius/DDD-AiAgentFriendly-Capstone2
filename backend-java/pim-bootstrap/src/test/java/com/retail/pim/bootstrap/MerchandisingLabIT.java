package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.MerchandisingLab;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Key;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Kind;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Revision;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.State;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresMerchandisingRelationships;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MerchandisingLabIT {
    private static final String ISSUER = "https://merchandising-lab.example.invalid";
    private static final Actor AUTHOR = new Actor(ISSUER, "synthetic-author", ActorType.HUMAN);
    private static final Actor STEWARD = new Actor(ISSUER, "synthetic-steward", ActorType.HUMAN);
    private static final Actor READER = new Actor(ISSUER, "synthetic-reader", ActorType.HUMAN);
    private static final PimJwtIdentity IDENTITY = new PimJwtIdentity(ISSUER, "pim", Map.of("lab", ActorType.HUMAN));
    private static final Map<String, AttributeValue> FIELDS = Map.of("approved", AttributeValue.ofBoolean(true));

    @Test
    void reviewsTwoAdvisoryRelationshipTypesAndKeepsCurrentEligibilityIndependent() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (var script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "27-catalog-merchandising.sql")) {
                database.applyScript(script);
            }
            Map<Key, MerchandisingLab.Grant> grants;
            Key accessory;
            Key alternative;
            var author = token(AUTHOR);
            var steward = token(STEWARD);
            var reader = token(READER);
            try (var app = database.startApplication(ctx -> TestPropertyValues.of("pim.recovery.scoped-policy=true",
                    "pim.recovery.scoped-holds=true", "pim.recovery.fact-outbox=true").applyTo(ctx))) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("MERCH-LAB", "Synthetic merchandising", "")).getId();
                app.getBean(CategorySchemaService.class).publish(category, 0,
                        Map.of("approved", new Definition(Type.BOOLEAN, null, true, null, Set.of())));
                app.getBean(ComplianceRuleRepository.class).save(new ComplianceRule("MERCH-LAB", "Lab approval",
                        null, 20, RuleSeverity.BLOCKING, RuleScope.of(List.of("MERCH-LAB"), List.of("VN"),
                        List.of("ONLINE")), "{\"==\":[{\"var\":\"approved\"},true]}", "Approval required", true));

                var bottle = released(app, category, "BOTTLE");
                var sleeve = released(app, category, "SLEEVE");
                var flask = released(app, category, "FLASK");
                var missing = new Target(flask.familyId(), UUID.randomUUID());
                accessory = new Key(bottle.skuId(), sleeve.skuId(), Kind.ACCESSORY);
                alternative = new Key(bottle.skuId(), flask.skuId(), Kind.ALTERNATIVE);
                var invalid = new Key(bottle.skuId(), missing.skuId(), Kind.ACCESSORY);
                var fitEvidence = UUID.randomUUID();
                var comparisonEvidence = UUID.randomUUID();
                grants = Map.of(accessory, grant(bottle, sleeve, fitEvidence),
                        alternative, grant(bottle, flask, comparisonEvidence), invalid, grant(bottle, missing, fitEvidence));
                var lab = assembly(app, grants);
                assertThatThrownBy(() -> lab.draft(reader, accessory, 0, fitEvidence, "Synthetic fit"))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> lab.draft(author, invalid, 0, fitEvidence, "Missing SKU"))
                        .isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.draft(author, new Key(bottle.skuId(), bottle.skuId(), Kind.ACCESSORY),
                        0, fitEvidence, "Self link")).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.draft(author, alternative, 0, fitEvidence, "Wrong evidence"))
                        .isInstanceOf(AccessDeniedException.class);

                assertThat(lab.draft(author, accessory, 0, fitEvidence, "Synthetic sleeve fit verified")).isEqualTo(1);
                assertThat(lab.current(reader, accessory)).isEmpty();
                assertThatThrownBy(() -> lab.draft(author, accessory, 0, fitEvidence, "Duplicate link"))
                        .isInstanceOf(DomainException.class).hasMessage("Relationship version conflict");
                assertThatThrownBy(() -> lab.review(author, accessory, 1)).isInstanceOf(AccessDeniedException.class);
                assertThat(lab.review(steward, accessory, 1)).isEqualTo(2);
                assertThat(lab.current(reader, accessory)).contains(new MerchandisingLab.PublishedLink(accessory, 2));
                assertThat(lab.draft(author, alternative, 0, comparisonEvidence,
                        "Synthetic comparison: flask is heavier and insulated")).isEqualTo(1);
                assertThat(lab.review(steward, alternative, 1)).isEqualTo(2);
                assertThat(lab.current(reader, alternative)).contains(new MerchandisingLab.PublishedLink(alternative, 2));
                assertThatThrownBy(() -> lab.history(reader, alternative)).isInstanceOf(AccessDeniedException.class);

                assertThat(lab.draft(author, accessory, 2, fitEvidence, "Revised synthetic sleeve fit")).isEqualTo(3);
                assertThat(lab.current(reader, accessory)).contains(new MerchandisingLab.PublishedLink(accessory, 2));
                assertThatThrownBy(() -> lab.withdraw(steward, accessory, 2)).isInstanceOf(DomainException.class);
                assertThat(lab.withdraw(steward, accessory, 3)).isEqualTo(4);
                assertThat(lab.current(reader, accessory)).isEmpty();
                assertThat(lab.draft(author, accessory, 4, fitEvidence, "Restored synthetic sleeve fit")).isEqualTo(5);
                assertThat(lab.review(steward, accessory, 5)).isEqualTo(6);

                var holds = app.getBean(ScopedHoldService.class);
                var holdActor = new ScopedHold.Actor(ISSUER, "synthetic-compliance");
                holds.place(UUID.randomUUID(), scope(flask), "Target hold", UUID.randomUUID(), holdActor);
                assertThat(lab.current(reader, alternative)).isEmpty();
                assertThat(lab.current(reader, accessory)).contains(new MerchandisingLab.PublishedLink(accessory, 6));
                holds.place(UUID.randomUUID(), scope(bottle), "Source hold", UUID.randomUUID(), holdActor);
                assertThat(ScopedPolicyAssessmentIT.availability(app, Set.of(sleeve)).check(sleeve, "VN", "ONLINE"))
                        .isEqualTo(com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Eligibility.ELIGIBLE);
                assertThat(lab.current(reader, accessory)).isEmpty();
                assertThat(lab.history(steward, alternative)).extracting(Revision::evidenceId)
                        .containsExactly(comparisonEvidence, comparisonEvidence);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.bundle_component", Long.class)).isZero();
            }
            try (var restarted = database.startApplication()) {
                var restored = assembly(restarted, grants);
                assertThat(restored.history(steward, accessory)).extracting(Revision::state)
                        .containsExactly(State.DRAFT, State.APPROVED, State.DRAFT, State.WITHDRAWN, State.DRAFT, State.APPROVED);
                assertThat(restored.history(steward, alternative)).extracting(Revision::state)
                        .containsExactly(State.DRAFT, State.APPROVED);
            }
        }
    }

    private static MerchandisingLab.Grant grant(Target source, Target target, UUID evidence) {
        return new MerchandisingLab.Grant(source, target, Set.of(AUTHOR), Set.of(STEWARD), Set.of(READER), Set.of(evidence));
    }

    private static MerchandisingLab assembly(ApplicationContext app, Map<Key, MerchandisingLab.Grant> grants) {
        return new MerchandisingLab(IDENTITY, new PostgresMerchandisingRelationships(app.getBean(JdbcTemplate.class)),
                ScopedPolicyAssessmentIT.availability(app, Set.of()), app.getBean(NamedParameterJdbcOperations.class),
                app.getBean(PlatformTransactionManager.class), grants);
    }

    private static Target released(ApplicationContext app, UUID category, String code) {
        var catalog = app.getBean(ProductLifecycleService.class);
        var family = catalog.createDraftProduct(new CreateDraftProductCommand(code, "Synthetic " + code, "",
                category, FIELDS, null));
        var sku = UUID.randomUUID();
        catalog.addVariant(family.getId(), new Variant(sku, code + "-SKU", "Synthetic " + code, BigDecimal.ONE, "USD",
                new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"), FIELDS,
                List.of(DigitalAsset.primaryImage("https://example.invalid/synthetic.png")), true));
        catalog.enrichProduct(family.getId(), Map.of("en", "Synthetic " + code), FIELDS);
        catalog.approveProduct(family.getId());
        catalog.publishReviewed(family.getId(), "VN", "ONLINE", new Publisher(ISSUER, "synthetic-publisher"));
        String envelope = app.getBean(JdbcTemplate.class).queryForObject("""
                SELECT envelope::text FROM catalog.recovery_fact_outbox WHERE family_id = ? AND sequence = 1
                """, String.class, family.getId());
        assertThat(app.getBean(RecoveryChannelInbox.class).accept(new ConsumerRecord<>(RecoveryChannelInbox.TOPIC,
                0, 0, family.getId().toString(), envelope))).isEqualTo(RecoveryChannelInbox.Result.APPLIED);
        return new Target(family.getId(), sku);
    }

    private static ScopedHold.Scope scope(Target target) {
        return new ScopedHold.Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE");
    }

    private static JwtAuthenticationToken token(Actor actor) {
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").issuer(ISSUER)
                .subject(actor.subject()).claim("azp", "lab").build();
        return (JwtAuthenticationToken) IDENTITY.authenticationConverter().convert(jwt);
    }
}
