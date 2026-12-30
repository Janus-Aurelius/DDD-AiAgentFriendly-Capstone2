package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.security.PimSchemaAdministration;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Issue;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Value;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Violation;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.infrastructure.persistence.PostgresSchemaPublishAudit;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CategorySchemaIT {
    @Test
    void narrowlyGrantsSchemaPublicationAndRollsBackIfAttributionFails() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("15-taxonomy-schema-admin-audit.sql");
            try (var app = database.startApplication()) {
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("SCHEMA-ADMIN", "Schema stewardship", "")).getId();
                String issuer = "https://issuer.example.invalid";
                var identity = new PimJwtIdentity(issuer, "pim", Map.of("human", ActorType.HUMAN, "machine", ActorType.MACHINE));
                var actor = new Actor(issuer, "schema-steward", ActorType.HUMAN);
                var grant = new PimSchemaAdministration.Grant(actor, category);
                var schemas = app.getBean(CategorySchemaService.class);
                var audit = app.getBean(PostgresSchemaPublishAudit.class);
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var commands = new PimSchemaAdministration(identity, app.getBean(PimCommandFailures.class), schemas, audit, tx, Map.of(grant, "schema-v1"));
                var definitions = Map.of("material", new Definition(Type.TEXT, null, true, null, Set.of()));
                var steward = schemaToken(identity, issuer, "human", actor.subject());
                assertThatThrownBy(() -> commands.publish(steward, UUID.randomUUID(), 0, definitions))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.publish(schemaToken(identity, issuer, "human", "policy-admin"), category, 0, definitions))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.publish(schemaToken(identity, issuer, "machine", actor.subject()), category, 0, definitions))
                        .isInstanceOf(AccessDeniedException.class);
                var receipt = commands.publish(steward, category, 0, definitions);
                assertThat(receipt.version()).isEqualTo(1);
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForMap("""
                        SELECT actor_issuer, actor_subject, category_id, grant_policy_version, expected_version, result_version
                        FROM taxonomy.schema_publish_audit WHERE decision_id = ?
                        """, receipt.decisionId())).containsEntry("actor_issuer", issuer)
                        .containsEntry("actor_subject", actor.subject()).containsEntry("category_id", category)
                        .containsEntry("grant_policy_version", "schema-v1").containsEntry("expected_version", 0L)
                        .containsEntry("result_version", 1L);
                assertThatThrownBy(() -> commands.publish(steward, category, 0, definitions))
                        .isInstanceOf(DomainException.class).hasMessage("Category schema version conflict");
                jdbc.execute("ALTER TABLE taxonomy.schema_publish_audit ADD CHECK (grant_policy_version <> 'fail-audit')");
                var failure = new PimSchemaAdministration(identity, app.getBean(PimCommandFailures.class), schemas, audit, tx, Map.of(grant, "fail-audit"));
                assertThatThrownBy(() -> failure.publish(steward, category, 1, definitions))
                        .isInstanceOf(DataIntegrityViolationException.class);
                assertThat(schemas.current(category).orElseThrow().version()).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM taxonomy.schema_publish_audit", Long.class)).isEqualTo(1L);
                CommandFailureAssertions.assertRecorded(app, "SCHEMA_PUBLISH");
            }
        }
    }

    private static JwtAuthenticationToken schemaToken(PimJwtIdentity identity, String issuer, String client, String subject) {
        var jwt = Jwt.withTokenValue("verified-schema-fixture").header("alg", "RS256")
                .issuer(issuer).subject(subject).claim("azp", client).build();
        return (JwtAuthenticationToken) identity.authenticationConverter().convert(jwt);
    }

    @Test
    void preservesOldDefinitionsAndValidatesIndependentCategoriesAfterRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            UUID drinkware;
            UUID lamps;
            UUID bottleId;
            var bottle = Map.of("capacity", new Value(750, "mL"), "sealed", new Value(true, null));
            try (var app = database.startApplication()) {
                var categories = app.getBean(CategoryRepository.class);
                var schemas = app.getBean(CategorySchemaService.class);
                drinkware = categories.save(CategoryNode.createRoot("DRINKWARE", "Drinkware", "")).getId();
                lamps = categories.save(CategoryNode.createRoot("DESK-LAMPS", "Desk lamps", "")).getId();
                var sealed = new Definition(Type.BOOLEAN, null, true, null, Set.of());
                schemas.publish(drinkware, 0, Map.of("capacity", measure(Type.INTEGER, "mL", "1"), "sealed", sealed));
                schemas.publish(lamps, 0, Map.of("ratedPower", measure(Type.DECIMAL, "W", "1")));
                assertThat(schemas.validateCurrent(lamps, 1, Map.of("ratedPower", new Value(new BigDecimal("12.5"), "W"))))
                        .isEmpty();
                assertThat(schemas.validateCurrent(lamps, 1, bottle)).contains(
                        new Violation("capacity", Issue.UNKNOWN_ATTRIBUTE), new Violation("ratedPower", Issue.REQUIRED));
                assertThat(schemas.validateCurrent(drinkware, 1,
                        Map.of("capacity", new Value("750", "mL"), "sealed", new Value(true, null))))
                        .containsExactly(new Violation("capacity", Issue.TYPE));
                assertThat(schemas.validateCurrent(drinkware, 1,
                        Map.of("capacity", new Value(750, "W"), "sealed", new Value(true, null))))
                        .containsExactly(new Violation("capacity", Issue.UNIT));
                assertThat(schemas.validateCurrent(UUID.randomUUID(), 1, Map.of()))
                        .containsExactly(new Violation(null, Issue.UNKNOWN_SCHEMA));
                var products = app.getBean(ProductRepository.class);
                bottleId = products.save(ProductFamily.createDraft("SCHEMA-BOTTLE", "Schema bottle", null, drinkware,
                        Map.of("capacity", AttributeValue.ofNumber(750, "mL"), "sealed", AttributeValue.ofBoolean(true)))).getId();
                schemas.publish(drinkware, 1, Map.of("capacity", measure(Type.INTEGER, "mL", "1000"), "sealed", sealed));
            }
            try (var app = database.startApplication()) {
                var schemas = app.getBean(CategorySchemaService.class);
                assertThat(schemas.current(drinkware).orElseThrow().version()).isEqualTo(2);
                assertThat(schemas.find(drinkware, 1).orElseThrow().definitions().get("capacity").minimum())
                        .isEqualByComparingTo("1");
                assertThat(schemas.validateHistorical(drinkware, 1, bottle)).isEmpty();
                assertThat(schemas.validateCurrent(drinkware, 1, bottle)).containsExactly(new Violation(null, Issue.STALE_SCHEMA));
                assertThat(schemas.validateCurrent(drinkware, 2, bottle)).containsExactly(new Violation("capacity", Issue.MINIMUM));
                assertThat(schemas.current(lamps).orElseThrow().version()).isEqualTo(1);
                var stored = app.getBean(ProductRepository.class).findById(bottleId).orElseThrow();
                var typed = new java.util.HashMap<String, Value>();
                stored.getAttributes().forEach((attribute, value) ->
                        typed.put(attribute, new Value(value.getValue(), value.getUnit())));
                assertThat(stored.getCategoryId()).isEqualTo(drinkware);
                assertThat(schemas.validateHistorical(stored.getCategoryId(), 1, typed)).isEmpty();
                assertThat(schemas.validateCurrent(lamps, 1, typed))
                        .contains(new Violation("capacity", Issue.UNKNOWN_ATTRIBUTE));
                assertThat(schemas.validateCurrent(drinkware, 2, typed))
                        .containsExactly(new Violation("capacity", Issue.MINIMUM));
            }
        }
    }

    @Test
    void competingPublicationUsesExpectedVersionAndRollbackLeavesNoNewSchema() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            try (var app = database.startApplication()) {
                var categories = app.getBean(CategoryRepository.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var id = categories.save(CategoryNode.createRoot("FIXTURE", "Fixture", "")).getId();
                var fields = Map.of("finish", new Definition(Type.TEXT, null, true, null, Set.of("matte", "gloss")));
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var started = new CountDownLatch(1);
                    var competing = tx.execute(status -> {
                        schemas.publish(id, 0, fields);
                        var future = executor.submit(() -> {
                            started.countDown();
                            return schemas.publish(id, 0, fields);
                        });
                        assertThatCode(() -> assertThat(started.await(5, TimeUnit.SECONDS)).isTrue())
                                .doesNotThrowAnyException();
                        assertThatThrownBy(() -> future.get(250, TimeUnit.MILLISECONDS))
                                .isInstanceOf(TimeoutException.class);
                        return future;
                    });
                    assertThatThrownBy(() -> competing.get(10, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(DomainException.class);
                } finally {
                    executor.shutdownNow();
                }
                tx.executeWithoutResult(status -> {
                    schemas.publish(id, 1, fields);
                    status.setRollbackOnly();
                });
                assertThat(schemas.current(id).orElseThrow().version()).isEqualTo(1);
                assertThat(schemas.find(id, 2)).isEmpty();
                assertThat(schemas.validateCurrent(id, 1, Map.of("finish", new Value("polished", null))))
                        .containsExactly(new Violation("finish", Issue.ALLOWED_VALUE));
            }
        }
    }

    private static Definition measure(Type type, String unit, String minimum) {
        return new Definition(type, unit, true, new BigDecimal(minimum), Set.of());
    }
}
