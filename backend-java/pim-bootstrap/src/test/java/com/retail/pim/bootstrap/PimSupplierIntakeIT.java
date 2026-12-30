package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.security.PimSupplierIntake;
import com.retail.pim.bootstrap.security.ReviewedSupplierMapping;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Quarantine;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake.Submission;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimSupplierIntakeIT {
    private static final String ISSUER = "https://issuer.example.invalid";
    private static final String CODE = "SUPPLIER-CODE";
    private static final String VALID = """
            {"attributes":{"capacity":{"value":500,"unit":"mL"}}}
            """;
    private static final String INVALID = """
            {"attributes":{"capacity":{"value":500,"unit":"W"}}}
            """;

    @Test
    void retainsRawEvidenceAndAuthorizesIdempotentCorrectionsWithoutCanonicalWrites() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("19-catalog-supplier-intake.sql");
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("supplier", ActorType.MACHINE));
            var primary = new Actor(ISSUER, "supplier-one", ActorType.MACHINE);
            var secondary = new Actor(ISSUER, "supplier-two", ActorType.MACHINE);
            var token = authenticated(identity, primary.subject());
            var otherToken = authenticated(identity, secondary.subject());
            UUID firstSupplier = UUID.randomUUID();
            UUID secondSupplier = UUID.randomUUID();
            UUID evidence = UUID.randomUUID();
            Set<PimSupplierIntake.Grant> grants;
            Submission correction;
            Receipt corrected;
            Receipt quarantined;
            try (var app = database.startApplication()) {
                var categories = app.getBean(CategoryRepository.class);
                var category = categories.save(CategoryNode.createRoot("INTAKE", "Supplier fixture", "")).getId();
                var schemas = app.getBean(CategorySchemaService.class);
                var definitions = Map.of("capacity", new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of()));
                schemas.publish(category, 0, definitions);
                grants = Set.of(new PimSupplierIntake.Grant(primary, firstSupplier, category, Set.of(evidence)),
                        new PimSupplierIntake.Grant(secondary, secondSupplier, category, Set.of(evidence)));
                var commands = commands(app, identity, grants);
                var jdbc = app.getBean(JdbcTemplate.class);
                var invalid = submission(firstSupplier, category, evidence, null, INVALID);
                assertThatThrownBy(() -> commands.stage(otherToken, invalid)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.stage(token, submission(firstSupplier, category, evidence, null, "x".repeat(65_537))))
                        .isInstanceOf(DomainException.class).hasMessage("Invalid supplier submission envelope");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.supplier_submission", Long.class)).isZero();
                CommandFailureAssertions.assertRecorded(app, "SUPPLIER_STAGE");

                quarantined = commands.stage(token, invalid);
                assertThat(quarantined.quarantine()).isEqualTo(Quarantine.SCHEMA);
                assertThat(commands.stage(token, invalid)).isEqualTo(quarantined);
                assertThatThrownBy(() -> commands.stage(token, new Submission(firstSupplier, invalid.key(),
                        CODE, category, 1, evidence, null, VALID))).isInstanceOf(DomainException.class)
                        .hasMessage("Supplier submission key is already in use");
                assertThat(commands.stage(token, submission(firstSupplier, category, null, null, VALID)).quarantine())
                        .isEqualTo(Quarantine.EVIDENCE);
                assertThat(commands.stage(token, submission(firstSupplier, category, evidence, null, "{")).quarantine())
                        .isEqualTo(Quarantine.MALFORMED);
                assertThat(commands.stage(token, submission(firstSupplier, category, evidence, null,
                        VALID.replace("500", "\"500\""))).quarantine()).isEqualTo(Quarantine.SCHEMA);
                assertThatThrownBy(() -> commands.stage(otherToken,
                        submission(secondSupplier, category, evidence, quarantined.id(), VALID)))
                        .isInstanceOf(AccessDeniedException.class);

                var other = commands.stage(otherToken, new Submission(secondSupplier, invalid.key(),
                        CODE, category, 1, evidence, null, VALID));
                assertThat(other.quarantine()).isNull();
                assertThat(other.id()).isNotEqualTo(quarantined.id());
                correction = submission(firstSupplier, category, evidence, quarantined.id(), VALID);
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.executeWithoutResult(status -> {
                    assertThat(commands.stage(token, correction).quarantine()).isNull();
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.supplier_submission", Long.class)).isEqualTo(5);

                var ready = new CountDownLatch(2);
                var executor = Executors.newFixedThreadPool(2);
                try {
                    java.util.concurrent.Callable<Receipt> retry = () -> {
                        ready.countDown();
                        if (!ready.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Second intake attempt did not start");
                        }
                        return commands.stage(token, correction);
                    };
                    var first = executor.submit(retry);
                    var second = executor.submit(retry);
                    corrected = first.get(15, TimeUnit.SECONDS);
                    assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(corrected);
                } finally {
                    executor.shutdownNow();
                }
                assertThat(corrected.quarantine()).isNull();
                schemas.publish(category, 1, definitions);
                assertThat(commands.stage(token, correction)).isEqualTo(corrected);
                assertThat(commands.stage(token, submission(firstSupplier, category, evidence, null, VALID)).quarantine())
                        .isEqualTo(Quarantine.SCHEMA);
            }
            try (var app = database.startApplication()) {
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(commands(app, identity, grants).stage(token, correction)).isEqualTo(corrected);
                assertThat(jdbc.queryForMap("""
                        SELECT raw_payload, quarantine_reason FROM catalog.supplier_submission WHERE id = ?
                        """, quarantined.id())).containsEntry("raw_payload", INVALID).containsEntry("quarantine_reason", "SCHEMA");
                assertThat(jdbc.queryForMap("""
                        SELECT corrects_id, actor_subject, raw_payload, evidence_id,
                               normalized_attributes->'capacity'->>'unit' AS unit,
                               (normalized_attributes->'capacity'->>'value')::integer AS quantity
                        FROM catalog.supplier_submission WHERE id = ?
                        """, corrected.id())).containsEntry("corrects_id", quarantined.id())
                        .containsEntry("actor_subject", primary.subject()).containsEntry("raw_payload", VALID)
                        .containsEntry("evidence_id", evidence).containsEntry("unit", "mL").containsEntry("quantity", 500);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.supplier_submission", Long.class)).isEqualTo(7);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.product_family", Long.class)).isZero();
            }
        }
    }

    @Test
    void runsReviewedMappingsAndRollbackForRegisteredFictionalSuppliers() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("19-catalog-supplier-intake.sql");
            try (var app = database.startApplication()) {
                var suppliers = SyntheticSupplierFixtures.SUPPLIERS;
                var issuer = suppliers.get(0).actor().issuer();
                var identity = new PimJwtIdentity(issuer, "pim", Map.of("supplier", ActorType.MACHINE));
                var categories = app.getBean(CategoryRepository.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var grants = new HashSet<PimSupplierIntake.Grant>();
                var original = new HashSet<ReviewedSupplierMapping>();
                var revised = new HashSet<ReviewedSupplierMapping>();
                for (var supplier : suppliers) {
                    var category = categories.save(CategoryNode.createRoot(
                            "synthetic-" + supplier.name(), "Synthetic " + supplier.name(), "")).getId();
                    schemas.publish(category, 0, Map.of(supplier.target(), supplier.definition()));
                    grants.add(supplier.registration(category));
                    original.add(supplier.reviewedMapping(category, 1));
                    revised.add(supplier.reviewedMapping(category, 2));
                }
                var v1 = commands(app, identity, grants, original);
                var v2 = commands(app, identity, grants, revised);
                var jdbc = app.getBean(JdbcTemplate.class);
                for (int index = 0; index < suppliers.size(); index++) {
                    var supplier = suppliers.get(index);
                    var other = suppliers.get((index + 1) % suppliers.size());
                    var category = grants.stream().filter(grant -> grant.supplierId().equals(supplier.id()))
                            .findFirst().orElseThrow().categoryId();
                    var token = authenticated(identity, supplier.actor());
                    var raw = supplier.payload(supplier.originalField(), supplier.unit());
                    var drift = supplier.payload(supplier.revisedField(), supplier.unit());
                    var input = submission(supplier.id(), category, supplier.evidenceId(), null, raw);
                    assertThatThrownBy(() -> v1.stage(authenticated(identity, other.actor()), input))
                            .isInstanceOf(AccessDeniedException.class);
                    assertThatThrownBy(() -> new ReviewedSupplierMapping(supplier.id(), category, 1,
                            UUID.randomUUID(), 3, "", "", Map.of("unreviewed", supplier.target())))
                            .isInstanceOf(IllegalArgumentException.class);
                    assertThat(v1.stage(token, submission(supplier.id(), category, other.evidenceId(), null, raw))
                            .quarantine()).isEqualTo(Quarantine.EVIDENCE);
                    assertThat(v1.stage(token, submission(supplier.id(), category, supplier.evidenceId(), null,
                            supplier.payload(supplier.originalField(), "invalid-unit"))).quarantine())
                            .isEqualTo(Quarantine.SCHEMA);
                    assertThat(v1.stage(token, submission(supplier.id(), category, supplier.evidenceId(), null,
                            "{\"mappingVersion\":2," + raw.substring(1))).quarantine()).isEqualTo(Quarantine.MALFORMED);
                    var driftInput = submission(supplier.id(), category, supplier.evidenceId(), null, drift);
                    var quarantined = v1.stage(token, driftInput);
                    assertThat(quarantined.quarantine()).isEqualTo(Quarantine.SCHEMA);

                    var old = v1.stage(token, input);
                    assertThat(old.quarantine()).isNull();
                    assertThat(v2.stage(token, input)).isEqualTo(old);
                    assertThat(v2.stage(token, driftInput)).isEqualTo(quarantined);
                    var correction = submission(supplier.id(), category, supplier.evidenceId(), quarantined.id(), drift);
                    var newer = v2.stage(token, correction);
                    assertThat(newer.quarantine()).isNull();
                    assertThat(v1.stage(token, correction)).isEqualTo(newer);
                    var rolledBack = v1.stage(token, submission(supplier.id(), category, supplier.evidenceId(), null, raw));
                    assertThat(rolledBack.quarantine()).isNull();
                    assertThat(jdbc.queryForList("""
                            SELECT mapping_evidence->>'version'
                            FROM catalog.supplier_submission
                            WHERE supplier_id = ? AND normalized_attributes = ?::jsonb
                            ORDER BY recorded_at
                            """, String.class, supplier.id(), supplier.attributes(supplier.target(), supplier.unit())))
                            .containsExactly("1", "2", "1");
                    assertThat(jdbc.queryForObject("""
                            SELECT raw_payload FROM catalog.supplier_submission
                            WHERE id = ? AND mapping_evidence->>'reviewReference' = ?
                            AND mapping_evidence->>'reviewer' = 'synthetic-lab/taxonomy-steward'
                            """, String.class, old.id(), supplier.reviewedMapping(category, 1).reviewReference()))
                            .isEqualTo(raw);
                }
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.product_family", Long.class)).isZero();
            }
        }
    }

    private static Submission submission(UUID supplier, UUID category, UUID evidence, UUID corrects, String raw) {
        return new Submission(supplier, UUID.randomUUID(), CODE, category, 1, evidence, corrects, raw);
    }

    private static PimSupplierIntake commands(ApplicationContext app, PimJwtIdentity identity,
                                              Set<PimSupplierIntake.Grant> grants) {
        return commands(app, identity, grants, Set.of());
    }

    private static PimSupplierIntake commands(ApplicationContext app, PimJwtIdentity identity,
                                              Set<PimSupplierIntake.Grant> grants,
                                              Set<ReviewedSupplierMapping> mappings) {
        return new PimSupplierIntake(identity, app.getBean(PimCommandFailures.class),
                app.getBean(PostgresSupplierIntake.class), app.getBean(CategorySchemaService.class),
                app.getBean(TaxonomyReleaseReadGuard.class),
                new TransactionTemplate(app.getBean(PlatformTransactionManager.class)),
                app.getBean(ObjectMapper.class), grants, mappings);
    }

    private static JwtAuthenticationToken authenticated(PimJwtIdentity identity, String subject) {
        return authenticated(identity, new Actor(ISSUER, subject, ActorType.MACHINE));
    }

    private static JwtAuthenticationToken authenticated(PimJwtIdentity identity, Actor actor) {
        var jwt = Jwt.withTokenValue("supplier-fixture").header("alg", "RS256").issuer(actor.issuer())
                .subject(actor.subject()).claim("azp", "supplier").build();
        return (JwtAuthenticationToken) identity.authenticationConverter().convert(jwt);
    }
}
