package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimReleaseCommands;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.domain.service.SkuActivationEvidence;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import org.springframework.boot.test.util.TestPropertyValues;

import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimCatalogDiscovery;
import com.retail.pim.catalog.infrastructure.persistence.PostgresCatalogReleaseHistory;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimDraftCommands;
import com.retail.pim.bootstrap.security.PimSupplierIntake;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.security.PimProposalCommands;
import com.retail.pim.bootstrap.security.PimProposalEvidence;
import com.retail.pim.bootstrap.security.PimProposalReviews;
import com.retail.pim.bootstrap.security.PimSupplierProposals;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake;
import com.retail.pim.bootstrap.security.PimProposalPromotions;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalPromotions.Reviewed;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ProposalConflict;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import org.springframework.context.ApplicationContext;
import com.retail.pim.bootstrap.security.PimProposalCommands.EvidenceBinding;
import com.retail.pim.bootstrap.security.PimProposalCommands.Grant;
import com.retail.pim.bootstrap.security.PimProposalCommands.Request;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Evidence;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Outcome;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ReviewReceipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Receipt;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimProposalSubmissionIT {
    private static final String ISSUER = "https://issuer.example.invalid";

    @Test
    void savesOnlyAnAuthorizedTypedProposalAndReplaysItsExactReceiptAfterRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("12-catalog-proposal-submissions.sql");
            database.applyScript("13-catalog-proposal-review.sql");
            database.applyScript("14-catalog-evidence-read-failure.sql");
            database.applyScript("17-catalog-proposal-confidence.sql");
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("fixture", ActorType.MACHINE, "human", ActorType.HUMAN));
            var actor = new Actor(ISSUER, "proposal-fixture", ActorType.MACHINE);
            var token = authenticated(identity, actor.subject());
            var initial = Map.of("capacity", AttributeValue.ofNumber(350, "mL"));
            var diff = Map.of("capacity", AttributeValue.ofNumber(500, "mL"),
                    "finish", AttributeValue.ofString("fixture-restricted"));
            var bound = new Evidence(UUID.randomUUID(), "synthetic-intake", UUID.randomUUID());
            var alternativeEvidence = new Evidence(UUID.randomUUID(), "synthetic-correction", UUID.randomUUID());
            Target target;
            Request accepted;
            Receipt receipt;
            try (var app = database.startApplication()) {
                var catalog = app.getBean(ProductLifecycleService.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("PROPOSAL-IT", "Proposal fixture", "")).getId();
                var definitions = Map.of("capacity", new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of()),
                        "finish", new Definition(Type.TEXT, null, false, null, Set.of()));
                schemas.publish(category, 0, definitions);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand(
                        "PROPOSAL-FAMILY", "Fixture", "", category, initial, null));
                var sku = UUID.randomUUID();
                var stored = catalog.addVariant(family.getId(), new Variant(sku, "PROPOSAL-SKU",
                        "SKU fixture", null, null, null, Map.of(), List.of(), false));
                target = new Target(stored.getId(), sku, category, stored.getVersion(),
                        stored.getVariantBySku("PROPOSAL-SKU").getPublishedVersion(), 1);
                var mismatchedSku = new Target(target.familyId(), UUID.randomUUID(), category,
                        target.familyVersion(), target.skuVersion(), 1);
                var commands = commands(app, identity, actor, target, bound, mismatchedSku, alternativeEvidence);
                accepted = new Request(UUID.randomUUID(), target, bound.id(), diff, new BigDecimal("0.99"));

                assertThatThrownBy(() -> commands.submit(null, accepted)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.submit(authenticated(identity, "other"), accepted))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), mismatchedSku, bound.id(), diff)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, null, diff)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, bound.id(),
                        Map.of("capacity", AttributeValue.ofNumber(500, "mL"), "protected", AttributeValue.ofBoolean(true)))))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, bound.id(),
                        Map.of("capacity", AttributeValue.ofString("500"))))).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, bound.id(),
                        Map.of("capacity", AttributeValue.ofNumber(500, "W"))))).isInstanceOf(DomainException.class);
                var stale = new Target(target.familyId(), sku, category, target.familyVersion() - 1, target.skuVersion(), 1);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), stale, bound.id(), diff)))
                        .isInstanceOf(DomainException.class).hasMessage("Proposal base content changed");
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_submission", Long.class)).isZero();
                CommandFailureAssertions.assertRecorded(app, "PROPOSAL_SUBMIT");

                var transactions = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                transactions.executeWithoutResult(status -> {
                    commands.submit(token, accepted);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_submission", Long.class)).isEqualTo(1L);
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_submission", Long.class)).isZero();

                var json = app.getBean(ObjectMapper.class);
                var noEvidence = new PimProposalEvidence(identity, app.getBean(PostgresProposalSubmissions.class),
                        transactions, Map.of());
                var subject = new PimCatalogDiscovery.Subject(target.familyId(), target.skuId(), target.categoryId());
                var discovery = new PimCatalogDiscovery(identity, app.getBean(ProductRepository.class), schemas,
                        app.getBean(PostgresCatalogReleaseHistory.class), app.getBean(PostgresProposalSubmissions.class),
                        transactions, Map.of(new PimCatalogDiscovery.Access(actor, subject),
                        new PimCatalogDiscovery.Grant(Set.of("capacity", "finish"), true, Set.of())));
                Receipt httpReceipt;
                try (var provider = new LoopbackProposalProvider(commands, noEvidence, null, null, discovery,
                        Map.of("Bearer submit-fixture", token, "Bearer unrelated-fixture", authenticated(identity, "other")))) {
                    assertThat(call(provider, "/proposals", null, json, accepted).statusCode()).isEqualTo(401);
                    assertThat(call(provider, "/proposals", "unrelated-fixture", json, accepted).statusCode()).isEqualTo(403);
                    assertThat(call(provider, "/proposals", "submit-fixture", json,
                            new Request(UUID.randomUUID(), mismatchedSku, bound.id(), diff)).statusCode()).isEqualTo(403);
                    assertThat(call(provider, "/proposals", "submit-fixture", json,
                            new Request(UUID.randomUUID(), target, null, diff)).statusCode()).isEqualTo(403);
                    assertThat(call(provider, "/proposals", "submit-fixture", json,
                            new Request(UUID.randomUUID(), target, bound.id(),
                                    Map.of("capacity", AttributeValue.ofNumber(500, "W")))).statusCode()).isEqualTo(422);
                    var conflict = call(provider, "/proposals", "submit-fixture", json,
                            new Request(UUID.randomUUID(), stale, bound.id(), diff));
                    assertThat(conflict.statusCode()).isEqualTo(409);
                    assertThat(conflict.body()).isEqualTo("{\"error\":\"proposal_conflict\"}");
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_submission", Long.class)).isZero();

                    var posted = call(provider, "/proposals", "submit-fixture", json, accepted);
                    assertThat(posted.statusCode()).isEqualTo(200);
                    httpReceipt = json.readValue(posted.body(), Receipt.class);
                    assertThat(httpReceipt.status()).isEqualTo("PENDING_REVIEW");
                    assertThat(call(provider, "/proposals", "submit-fixture", json, accepted).body()).isEqualTo(posted.body());
                    var canonicalDiff = new java.util.LinkedHashMap<String, AttributeValue>();
                    canonicalDiff.put("finish", diff.get("finish"));
                    canonicalDiff.put("capacity", AttributeValue.ofNumber(new BigDecimal("500.0"), "mL"));
                    var equivalent = new Request(accepted.key(), target, bound.id(), canonicalDiff, new BigDecimal("0.990"));
                    assertThat(call(provider, "/proposals", "submit-fixture", json, equivalent).body())
                            .isEqualTo(posted.body());
                    assertThat(call(provider, "/proposals", "submit-fixture", json,
                            new Request(accepted.key(), target, alternativeEvidence.id(), diff, accepted.confidence()))
                            .statusCode()).isEqualTo(409);
                    assertThat(call(provider, "/proposals", "submit-fixture", json,
                            new Request(accepted.key(), target, bound.id(), diff, BigDecimal.ZERO)).statusCode()).isEqualTo(409);
                    assertThat(call(provider, "/promote", "submit-fixture", json, accepted).statusCode()).isEqualTo(404);
                    verifySemanticProposalAdapter(provider, json, accepted, httpReceipt);
                }

                var ready = new CountDownLatch(2);
                var executor = Executors.newFixedThreadPool(2);
                try {
                    java.util.concurrent.Callable<Receipt> submit = () -> {
                        ready.countDown();
                        if (!ready.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Second proposal submission did not start");
                        }
                        return commands.submit(token, accepted);
                    };
                    var first = executor.submit(submit);
                    var second = executor.submit(submit);
                    receipt = first.get(15, TimeUnit.SECONDS);
                    assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(receipt);
                    assertThat(receipt).isEqualTo(httpReceipt);
                } finally {
                    executor.shutdownNow();
                }
                assertThat(receipt.status()).isEqualTo("PENDING_REVIEW");
                assertThatThrownBy(() -> commands.submit(token, new Request(accepted.key(), target, bound.id(), diff,
                        new BigDecimal("0.97")))).isInstanceOf(DomainException.class)
                        .hasMessage("Proposal submission key is already in use");
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, bound.id(), diff,
                        new BigDecimal("1.01")))).isInstanceOf(DomainException.class)
                        .hasMessage("Proposal confidence must be between zero and one");
                assertThatThrownBy(() -> commands.submit(token, new Request(accepted.key(), target, bound.id(),
                        Map.of("capacity", AttributeValue.ofNumber(600, "mL")))))
                        .isInstanceOf(DomainException.class).hasMessage("Proposal submission key is already in use");
                schemas.publish(category, 1, definitions);
                assertThatThrownBy(() -> commands.submit(token, new Request(UUID.randomUUID(), target, bound.id(), diff)))
                        .isInstanceOf(DomainException.class);
                assertThat(catalog.getProductById(target.familyId()).getVersion()).isEqualTo(target.familyVersion());
                assertThat(catalog.getProductById(target.familyId()).getAttributes()).isEqualTo(initial);
            }
            try (var app = database.startApplication()) {
                var commands = commands(app, identity, actor, target, bound, target);
                assertThat(commands.submit(token, accepted)).isEqualTo(receipt);
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_submission", Long.class)).isEqualTo(1L);
                assertThat(jdbc.queryForObject("SELECT confidence FROM catalog.proposal_submission WHERE id = ?",
                        BigDecimal.class, receipt.id())).isEqualByComparingTo(accepted.confidence());
                assertThat(jdbc.queryForMap("""
                        SELECT actor_issuer, actor_subject, actor_type, family_id, sku_id, category_id, family_version,
                               sku_version, schema_version, evidence_id, source, run_id,
                               field_diff->'capacity'->>'type' AS attribute_type,
                               field_diff->'capacity'->>'unit' AS unit,
                               jsonb_typeof(field_diff->'capacity'->'value') AS value_type,
                               (field_diff->'capacity'->>'value')::integer AS proposed_value
                        FROM catalog.proposal_submission WHERE id = ?
                        """, receipt.id())).containsEntry("actor_issuer", ISSUER).containsEntry("actor_subject", actor.subject())
                        .containsEntry("actor_type", "MACHINE").containsEntry("family_id", target.familyId())
                        .containsEntry("sku_id", target.skuId()).containsEntry("category_id", target.categoryId())
                        .containsEntry("family_version", target.familyVersion()).containsEntry("sku_version", target.skuVersion())
                        .containsEntry("schema_version", 1L).containsEntry("evidence_id", bound.id())
                        .containsEntry("source", bound.source()).containsEntry("run_id", bound.runId())
                        .containsEntry("attribute_type", "NUMBER").containsEntry("unit", "mL")
                        .containsEntry("value_type", "number").containsEntry("proposed_value", 500);

                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var reader = new Actor(ISSUER, "evidence-reader", ActorType.HUMAN);
                var readToken = authenticated(identity, "human", reader.subject());
                var viewRequest = new PimProposalEvidence.Request(receipt.id(), target, bound.id());
                var wrongEvidence = new PimProposalEvidence.Request(receipt.id(), target, UUID.randomUUID());
                var missing = new PimProposalEvidence.Request(UUID.randomUUID(), target, bound.id());
                var evidenceReads = new PimProposalEvidence(identity, app.getBean(PostgresProposalSubmissions.class), tx,
                        Map.of(new PimProposalEvidence.Grant(reader, viewRequest), Set.of("capacity"),
                                new PimProposalEvidence.Grant(reader, wrongEvidence), Set.of("capacity"),
                                new PimProposalEvidence.Grant(reader, missing), Set.of("capacity")));
                var json = app.getBean(ObjectMapper.class);
                try (var provider = new LoopbackProposalProvider(commands, evidenceReads,
                        Map.of("Bearer reader-fixture", readToken, "Bearer submit-fixture", token))) {
                    var read = call(provider, "/proposal-evidence", "reader-fixture", json, viewRequest);
                    assertThat(read.statusCode()).isEqualTo(200);
                    var body = json.readTree(read.body());
                    assertThat(body.path("proposalId").asText()).isEqualTo(receipt.id().toString());
                    assertThat(body.path("evidenceId").asText()).isEqualTo(bound.id().toString());
                    assertThat(body.path("fields").path("capacity").path("unit").asText()).isEqualTo("mL");
                    assertThat(body.path("fields").path("capacity").path("value").isNumber()).isTrue();
                    assertThat(body.path("fields").has("finish")).isFalse();
                    var denied = call(provider, "/proposal-evidence", "submit-fixture", json, viewRequest);
                    assertThat(denied.statusCode()).isEqualTo(403);
                    assertThat(denied.body()).isEqualTo("{\"error\":\"forbidden\"}");
                }
                var view = evidenceReads.read(readToken, viewRequest);
                assertThat(view.evidenceId()).isEqualTo(bound.id());
                assertThat(view.runId()).isEqualTo(bound.runId());
                assertThat(view.confidence()).isEqualByComparingTo("0.99");
                assertThat(view.status()).isEqualTo("PENDING_REVIEW");
                assertThat(view.fields().path("capacity").path("value").intValue()).isEqualTo(500);
                assertThat(view.fields().has("finish")).isFalse();
                assertThatThrownBy(() -> evidenceReads.read(token, viewRequest))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> evidenceReads.read(readToken, wrongEvidence))
                        .isInstanceOf(AccessDeniedException.class).hasMessage("Proposal evidence read is not permitted");
                assertThatThrownBy(() -> evidenceReads.read(readToken, missing))
                        .isInstanceOf(AccessDeniedException.class).hasMessage("Proposal evidence read is not permitted");
                assertThatThrownBy(() -> tx.executeWithoutResult(status -> evidenceReads.read(null, viewRequest)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM catalog.evidence_read_failure
                        WHERE reason = 'DENIED' AND actor_issuer IS NULL AND actor_subject IS NULL
                        """, Long.class)).isEqualTo(1L);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM catalog.evidence_read_failure
                        WHERE reason = 'DENIED' AND actor_subject = 'evidence-reader' AND actor_type = 'HUMAN'
                        """, Long.class)).isEqualTo(2L);

                jdbc.execute("ALTER TABLE catalog.proposal_submission RENAME TO proposal_submission_unavailable");
                assertThatThrownBy(() -> evidenceReads.read(readToken, viewRequest))
                        .isInstanceOf(DomainException.class).hasMessage("Proposal evidence is unavailable");
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM catalog.evidence_read_failure
                        WHERE reason = 'UNAVAILABLE' AND actor_subject = 'evidence-reader'
                        """, Long.class)).isEqualTo(1L);
            }
        }
    }

    @Test
    void requiresADistinctScopedHumanReviewerAndRecordsOneAttributableDecision() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("12-catalog-proposal-submissions.sql");
            database.applyScript("13-catalog-proposal-review.sql");
            database.applyScript("17-catalog-proposal-confidence.sql");
            database.applyScript("18-catalog-proposal-review-fields.sql");
            database.applyScript("19-catalog-supplier-intake.sql");
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("fixture", ActorType.MACHINE, "human", ActorType.HUMAN));
            var submitter = new Actor(ISSUER, "proposal-fixture", ActorType.MACHINE);
            var reviewer = new Actor(ISSUER, "reviewer", ActorType.HUMAN);
            var limited = new Actor(ISSUER, "limited-reviewer", ActorType.HUMAN);
            var humanSubmitter = new Actor(ISSUER, submitter.subject(), ActorType.HUMAN);
            var reviewToken = authenticated(identity, "human", reviewer.subject());
            var initial = Map.of("capacity", AttributeValue.ofNumber(350, "mL"));
            ReviewReceipt accepted;
            ReviewReceipt rejected;
            UUID proposalId;
            Target target;

            try (var app = database.startApplication()) {
                var catalog = app.getBean(ProductLifecycleService.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("REVIEW-IT", "Review fixture", "")).getId();
                var definitions = Map.of("capacity", new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of()),
                        "finish", new Definition(Type.TEXT, null, false, null, Set.of()));
                schemas.publish(category, 0, definitions);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand(
                        "REVIEW-FAMILY", "Fixture", "", category, initial, null));
                var sku = UUID.randomUUID();
                var stored = catalog.addVariant(family.getId(), new Variant(sku, "REVIEW-SKU", "SKU fixture",
                        null, null, null, Map.of(), List.of(), false));
                target = new Target(stored.getId(), sku, category, stored.getVersion(),
                        stored.getVariantBySku("REVIEW-SKU").getPublishedVersion(), 1);
                var evidence = new Evidence(UUID.randomUUID(), "synthetic-intake", UUID.randomUUID());
                var submissions = commands(app, identity, submitter, target, evidence, target);
                var diff = Map.of("capacity", AttributeValue.ofNumber(500, "mL"),
                        "finish", AttributeValue.ofString("matte"));
                var submitToken = authenticated(identity, submitter.subject());
                var failures = app.getBean(PimCommandFailures.class);
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var drafts = new PimDraftCommands(identity, failures, app.getBean(AuditedDraftCreation.class), "draft-v1",
                        Map.of(category, Set.of("capacity")), List.of(), List.of(
                                new PimDraftCommands.EditGrant(reviewer, family.getId(), category, diff.keySet())));
                assertThatThrownBy(() -> drafts.edit(reviewToken, family.getId(), target.familyVersion(), diff))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> drafts.edit(submitToken, family.getId(), target.familyVersion(), diff))
                        .isInstanceOf(AccessDeniedException.class);

                UUID supplierId = UUID.randomUUID();
                var supplier = new Actor(ISSUER, "supplier-fixture", ActorType.MACHINE);
                var intake = new PimSupplierIntake(identity, failures, app.getBean(PostgresSupplierIntake.class), schemas,
                        app.getBean(TaxonomyReleaseReadGuard.class), tx, app.getBean(ObjectMapper.class),
                        Set.of(new PimSupplierIntake.Grant(supplier, supplierId, category, Set.of(evidence.id()))));
                var source = intake.stage(authenticated(identity, supplier.subject()), new PostgresSupplierIntake.Submission(
                        supplierId, UUID.randomUUID(), "REVIEW-SUPPLIER", category, 1, evidence.id(), null,
                        """
                        {"attributes":{"capacity":{"value":500,"unit":"mL"}}}
                        """));
                assertThat(source.quarantine()).isNull();
                assertThat(catalog.getProductById(family.getId()).getAttributes()).isEqualTo(initial);
                proposalId = submissions.submit(submitToken, new Request(UUID.randomUUID(), target, evidence.id(), diff)).id();
                var rejectionTarget = submissions.submit(submitToken, new Request(UUID.randomUUID(), target, evidence.id(), diff));
                var staleTarget = submissions.submit(submitToken, new Request(UUID.randomUUID(), target, evidence.id(), diff));

                var approve = new PimProposalReviews.Request(proposalId, target, evidence.id(), Outcome.APPROVED);
                var reject = new PimProposalReviews.Request(rejectionTarget.id(), target, evidence.id(), Outcome.REJECTED);
                var stale = new PimProposalReviews.Request(staleTarget.id(), target, evidence.id(), Outcome.APPROVED);
                var wrongEvidence = new PimProposalReviews.Request(proposalId, target, UUID.randomUUID(), Outcome.APPROVED);
                var otherSku = new Target(target.familyId(), UUID.randomUUID(), category, target.familyVersion(), target.skuVersion(), 1);
                var wrongTarget = new PimProposalReviews.Request(proposalId, otherSku, evidence.id(), Outcome.APPROVED);
                var wrongVersion = new Target(target.familyId(), sku, category, target.familyVersion() + 1, target.skuVersion(), 1);
                var versionMismatch = new PimProposalReviews.Request(proposalId, wrongVersion, evidence.id(), Outcome.APPROVED);
                var fullFields = new PimProposalReviews.FieldPolicy("review-v1", Set.of("capacity", "finish"));
                var policies = Map.of(new PimProposalReviews.Grant(reviewer, approve), fullFields,
                        new PimProposalReviews.Grant(reviewer, reject), fullFields,
                        new PimProposalReviews.Grant(reviewer, stale), fullFields,
                        new PimProposalReviews.Grant(reviewer, wrongEvidence), fullFields,
                        new PimProposalReviews.Grant(reviewer, wrongTarget), fullFields,
                        new PimProposalReviews.Grant(reviewer, versionMismatch), fullFields,
                        new PimProposalReviews.Grant(humanSubmitter, approve), fullFields,
                        new PimProposalReviews.Grant(limited, approve),
                        new PimProposalReviews.FieldPolicy("limited-v1", Set.of("finish")));
                var reviews = new PimProposalReviews(identity, app.getBean(PimCommandFailures.class), catalog, schemas,
                        app.getBean(TaxonomyReleaseReadGuard.class), app.getBean(PostgresProposalSubmissions.class), tx, policies);
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThatThrownBy(() -> reviews.decide(null, approve)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(submitToken, approve)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(authenticated(identity, "human", "ungranted"), approve))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(authenticated(identity, "human", submitter.subject()), approve))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(authenticated(identity, "human", limited.subject()), approve))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(reviewToken, wrongEvidence)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(reviewToken, wrongTarget)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(reviewToken, versionMismatch)).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> reviews.decide(reviewToken,
                        new PimProposalReviews.Request(proposalId, target, evidence.id(), Outcome.REJECTED)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_review", Long.class)).isZero();
                CommandFailureAssertions.assertRecorded(app, "PROPOSAL_REVIEW");

                tx.executeWithoutResult(status -> {
                    reviews.decide(reviewToken, approve);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_review", Long.class)).isEqualTo(1L);
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_review", Long.class)).isZero();
                var viewRequest = new PimProposalEvidence.Request(proposalId, target, evidence.id());
                var evidenceReads = new PimProposalEvidence(identity, app.getBean(PostgresProposalSubmissions.class), tx,
                        Map.of(new PimProposalEvidence.Grant(reviewer, viewRequest), Set.of("capacity")));
                var json = app.getBean(ObjectMapper.class);
                try (var provider = new LoopbackProposalProvider(submissions, evidenceReads, reviews, Map.of(
                        "Bearer review-fixture", reviewToken, "Bearer machine-fixture", submitToken,
                        "Bearer self-fixture", authenticated(identity, "human", submitter.subject()),
                        "Bearer limited-fixture", authenticated(identity, "human", limited.subject())))) {
                    assertThat(call(provider, "/proposal-review", null, json, approve).statusCode()).isEqualTo(401);
                    for (String denied : List.of("machine-fixture", "self-fixture", "limited-fixture")) {
                        var response = call(provider, "/proposal-review", denied, json, approve);
                        assertThat(response.statusCode()).as(denied).isEqualTo(403);
                        assertThat(response.body()).isEqualTo("{\"error\":\"forbidden\"}");
                    }
                    assertThat(call(provider, "/proposal-review", "review-fixture", json, wrongEvidence).statusCode())
                            .isEqualTo(403);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_review", Long.class)).isZero();

                    var approval = call(provider, "/proposal-review", "review-fixture", json, approve);
                    var rejection = call(provider, "/proposal-review", "review-fixture", json, reject);
                    assertThat(approval.statusCode()).isEqualTo(200);
                    assertThat(rejection.statusCode()).isEqualTo(200);
                    accepted = json.readValue(approval.body(), ReviewReceipt.class);
                    rejected = json.readValue(rejection.body(), ReviewReceipt.class);
                    assertThat(accepted.proposalId()).isEqualTo(proposalId);
                    assertThat(accepted.outcome()).isEqualTo(Outcome.APPROVED);
                    assertThat(rejected.outcome()).isEqualTo(Outcome.REJECTED);

                    var read = call(provider, "/proposal-evidence", "review-fixture", json, viewRequest);
                    assertThat(read.statusCode()).isEqualTo(200);
                    assertThat(json.readTree(read.body()).path("status").asText()).isEqualTo("APPROVED");
                    assertThat(json.readTree(read.body()).path("fields").has("finish")).isFalse();
                    assertThat(call(provider, "/proposal-review", "review-fixture", json, approve).statusCode())
                            .isEqualTo(409);
                    schemas.publish(category, 1, definitions);
                    assertThat(call(provider, "/proposal-review", "review-fixture", json, stale).statusCode())
                            .isEqualTo(409);
                    assertThat(call(provider, "/promote", "review-fixture", json, approve).statusCode()).isEqualTo(404);
                }

                assertThat(catalog.getProductById(target.familyId()).getVersion()).isEqualTo(target.familyVersion());
            }

            try (var app = database.startApplication()) {
                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_review", Long.class)).isEqualTo(2L);
                assertThat(jdbc.queryForMap("""
                        SELECT r.proposal_id, r.reviewer_issuer, r.reviewer_subject, r.outcome, r.grant_policy_version,
                               p.actor_subject AS submitter, p.family_version, p.sku_version, p.schema_version,
                               r.prior_fields->'capacity'->>'source' AS capacity_source,
                               r.prior_fields->'capacity'->'value'->>'unit' AS capacity_unit,
                               (r.prior_fields->'capacity'->'value'->>'value')::integer AS prior_capacity,
                               r.prior_fields->'finish'->>'source' AS prior_finish
                        FROM catalog.proposal_review r JOIN catalog.proposal_submission p ON p.id = r.proposal_id
                        WHERE r.id = ?
                        """, accepted.id())).containsEntry("proposal_id", proposalId).containsEntry("reviewer_issuer", ISSUER)
                        .containsEntry("reviewer_subject", reviewer.subject()).containsEntry("outcome", "APPROVED")
                        .containsEntry("grant_policy_version", "review-v1").containsEntry("submitter", submitter.subject())
                        .containsEntry("family_version", target.familyVersion()).containsEntry("sku_version", target.skuVersion())
                        .containsEntry("schema_version", target.schemaVersion())
                        .containsEntry("capacity_source", "FAMILY").containsEntry("capacity_unit", "mL")
                        .containsEntry("prior_capacity", 350).containsEntry("prior_finish", "ABSENT");
                assertThat(jdbc.queryForObject("SELECT outcome FROM catalog.proposal_review WHERE id = ?", String.class,
                        rejected.id())).isEqualTo("REJECTED");
                assertThat(app.getBean(ProductLifecycleService.class).getProductById(target.familyId()).getAttributes())
                        .isEqualTo(initial);
            }
        }
    }

    @Test
    void promotesOneExactApprovedDraftAndRetainsItsReceiptAcrossRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (String script : List.of("07-scoped-policy-assessment.sql", "08-category-schema-versions.sql",
                    "09-release-eligibility-evidence.sql", "10-catalog-release-history.sql", "12-catalog-proposal-submissions.sql",
                    "13-catalog-proposal-review.sql", "17-catalog-proposal-confidence.sql",
                    "18-catalog-proposal-review-fields.sql", "19-catalog-supplier-intake.sql", "20-catalog-proposal-promotion.sql")) {
                database.applyScript(script);
            }
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("fixture", ActorType.MACHINE, "human", ActorType.HUMAN));
            var sender = new Actor(ISSUER, "proposal-fixture", ActorType.MACHINE);
            var reviewer = new Actor(ISSUER, "reviewer", ActorType.HUMAN);
            var promoter = new Actor(ISSUER, "promoter", ActorType.HUMAN);
            var token = authenticated(identity, "human", promoter.subject());
            var initial = Map.of("capacity", AttributeValue.ofNumber(350, "mL"));
            var evidence = new Evidence(UUID.randomUUID(), "fixture", UUID.randomUUID());
            UUID key = UUID.randomUUID();
            UUID otherKey = UUID.randomUUID();
            UUID winningKey;
            int winningCapacity;
            Reviewed winning;
            PostgresProposalPromotions.Receipt result;
            try (var app = database.startApplication()) {
                var catalog = app.getBean(ProductLifecycleService.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("PROMOTION-IT", "Promotion fixture", "")).getId();
                var definitions = Map.of("capacity", new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of()));
                schemas.publish(category, 0, definitions);
                var rules = app.getBean(ComplianceRuleRepository.class);
                rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
                var scope = RuleScope.of(List.of("PROMOTION-IT"), List.of("VN"), List.of("ONLINE"));
                rules.save(new ComplianceRule("PROMOTION", "Promotion", null, 20, RuleSeverity.BLOCKING,
                        scope, "false", "Fixture", true));

                var family = catalog.createDraftProduct(new CreateDraftProductCommand(
                        "PROMOTE", "Fixture", "", category, initial, null));
                UUID sku = UUID.randomUUID();
                var stored = catalog.addVariant(family.getId(), new Variant(sku, "PROMOTE-SKU", "Fixture",
                        null, null, null, Map.of(), List.of(), false));
                var target = new Target(family.getId(), sku, category, stored.getVersion(), 1, 1);
                var transaction = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var sources = app.getBean(PostgresSupplierIntake.class);
                UUID supplier = UUID.randomUUID();
                UUID unrelated = UUID.randomUUID();
                var stage = new PimSupplierIntake(identity, app.getBean(PimCommandFailures.class), sources, schemas,
                        app.getBean(TaxonomyReleaseReadGuard.class), transaction, new ObjectMapper(),
                        Set.of(new PimSupplierIntake.Grant(sender, supplier, category, Set.of(evidence.id())),
                                new PimSupplierIntake.Grant(sender, unrelated, category, Set.of(evidence.id()))));
                var service = new PimSupplierProposals(identity, app.getBean(PimCommandFailures.class), sources,
                        commands(app, identity, sender, target, evidence, target), transaction,
                        Map.of(new PimSupplierProposals.Source(supplier, "SHARED", category),
                                new PimSupplierProposals.Mapping(new PimSupplierProposals.Destination(family.getId(), sku),
                                        Set.of(sender))));
                var senderToken = authenticated(identity, sender.subject());
                var payload = "{\"attributes\":{\"capacity\":{\"value\":500,\"unit\":\"mL\"}}}";
                var staged = stage.stage(senderToken, new PostgresSupplierIntake.Submission(supplier, UUID.randomUUID(),
                        "SHARED", category, 1, evidence.id(), null, payload));
                var unmatched = stage.stage(senderToken, new PostgresSupplierIntake.Submission(unrelated, UUID.randomUUID(),
                        "SHARED", category, 1, evidence.id(), null, payload));
                var json = new ObjectMapper();
                var subject = new PimCatalogDiscovery.Subject(family.getId(), sku, category);
                var history = app.getBean(PostgresCatalogReleaseHistory.class);
                var historyScope = new PimCatalogDiscovery.Scope("VN", "ONLINE");
                var release = transaction.execute(status -> {
                    var manifest = json.createObjectNode();
                    manifest.set("attributes", json.valueToTree(Map.of("capacity", AttributeValue.ofNumber(300, "mL"),
                            "restricted", AttributeValue.ofString("internal"))));
                    var member = manifest.putArray("members").addObject();
                    member.put("id", sku.toString()).put("revision", 1).putObject("attributes");
                    return history.append(family.getId(), category, 1, "VN", "ONLINE", ISSUER, "fixture", manifest);
                });
                var discovery = new PimCatalogDiscovery(identity, app.getBean(ProductRepository.class), schemas,
                        history, app.getBean(PostgresProposalSubmissions.class), transaction,
                        Map.of(new PimCatalogDiscovery.Access(sender, subject),
                                new PimCatalogDiscovery.Grant(Set.of("capacity"), true, Set.of(historyScope))));
                UUID proposalId;
                try (var provider = new LoopbackProposalProvider(null, null, null, service, discovery,
                        Map.of("Bearer sender", senderToken, "Bearer outsider", token))) {
                    var working = call(provider, "/working", "sender", json, subject);
                    assertThat(working.statusCode()).isEqualTo(200);
                    var workingBody = json.readTree(working.body());
                    var discovered = json.treeToValue(workingBody.path("target"), Target.class);
                    assertThat(discovered).isEqualTo(target);
                    assertThat(workingBody.at("/values/capacity/value").asInt()).isEqualTo(350);
                    assertThat(workingBody.at("/definitions/capacity/unit").asText()).isEqualTo("mL");
                    assertThat(call(provider, "/working", "outsider", json, subject).statusCode()).isEqualTo(403);
                    assertThat(call(provider, "/working", "sender", json,
                            new PimCatalogDiscovery.Subject(family.getId(), UUID.randomUUID(), category))
                            .statusCode()).isEqualTo(403);
                    var past = call(provider, "/historical", "sender", json,
                            new LoopbackProposalProvider.Historical(subject, historyScope, release.version()));
                    assertThat(past.statusCode()).isEqualTo(200);
                    assertThat(json.readTree(past.body()).at("/values/capacity/value").asInt()).isEqualTo(300);
                    assertThat(json.readTree(past.body()).path("releaseId").asText()).isEqualTo(release.id().toString());
                    assertThat(past.body()).doesNotContain("restricted", "publisherSubject");
                    assertThat(call(provider, "/historical", "sender", json,
                            new LoopbackProposalProvider.Historical(subject, new PimCatalogDiscovery.Scope("US", "ONLINE"), 1))
                            .statusCode()).isEqualTo(403);
                    var request = new LoopbackProposalProvider.SupplierProposal(staged.id(), discovered.familyVersion(), discovered.skuVersion());
                    assertThat(call(provider, "/supplier-proposal", "sender", json,
                            new LoopbackProposalProvider.SupplierProposal(unmatched.id(), target.familyVersion(), 1)).statusCode())
                            .isEqualTo(403);
                    var response = call(provider, "/supplier-proposal", "sender", json, request);
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(call(provider, "/supplier-proposal", "sender", json, request).body()).isEqualTo(response.body());
                    proposalId = UUID.fromString(json.readTree(response.body()).path("id").asText());
                    var progress = new LoopbackProposalProvider.Progress(discovered, proposalId);
                    var visible = call(provider, "/proposal-progress", "sender", json, progress);
                    assertThat(visible.statusCode()).isEqualTo(200);
                    assertThat(visible.body()).isEqualTo("{\"status\":\"PENDING_REVIEW\",\"advice\":\"WAIT_FOR_REVIEW\"}");
                    assertThat(call(provider, "/proposal-progress", "outsider", json, progress).statusCode()).isEqualTo(403);
                }
                assertThat(app.getBean(JdbcTemplate.class).queryForMap("""
                        SELECT source, run_id, family_id FROM catalog.proposal_submission WHERE id = ?
                        """, proposalId)).containsEntry("source", "supplier-intake").containsEntry("run_id", staged.id())
                        .containsEntry("family_id", family.getId());
                var first = approve(app, identity, reviewer, target, evidence, proposalId);
                var other = approved(app, identity, sender, reviewer, target, evidence, 510);
                var wrongSku = new Reviewed(first.proposalId(), first.decisionId(),
                        new Target(target.familyId(), UUID.randomUUID(), category, target.familyVersion(), 1, 1),
                        "VN", "ONLINE");
                var commands = promotions(app, identity, promoter, first, other, wrongSku);
                var jdbc = app.getBean(JdbcTemplate.class);
                long outbox = jdbc.queryForObject("SELECT count(*) FROM catalog.outbox_event", Long.class);
                assertThatThrownBy(() -> commands.promote(authenticated(identity, sender.subject()), first, key))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.promote(token, wrongSku, key)).isInstanceOf(ProposalConflict.class);
                assertThatThrownBy(() -> commands.promote(token, first, key)).isInstanceOf(ProposalConflict.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_promotion", Long.class)).isZero();
                assertThat(catalog.getProductById(target.familyId()).getVersion()).isEqualTo(target.familyVersion());

                rules.save(new ComplianceRule("PROMOTION", "Promotion", null, 20, RuleSeverity.BLOCKING,
                        scope, "true", "Fixture", true));
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.executeWithoutResult(status -> {
                    commands.promote(token, first, key);
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_promotion", Long.class)).isZero();
                assertThat(catalog.getProductById(target.familyId()).getVersion()).isEqualTo(target.familyVersion());

                var ready = new CountDownLatch(2);
                var executor = Executors.newFixedThreadPool(2);
                try {
                    var a = executor.submit(() -> competingPromotion(commands, token, first, key, ready));
                    var b = executor.submit(() -> competingPromotion(commands, token, other, otherKey, ready));
                    var outcomes = java.util.stream.Stream.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS))
                            .flatMap(java.util.Optional::stream).toList();
                    assertThat(outcomes).hasSize(1);
                    result = outcomes.get(0);
                } finally {
                    executor.shutdownNow();
                }
                winning = result.proposalId().equals(first.proposalId()) ? first : other;
                var staleReview = winning.equals(first) ? other : first;
                assertThat(discovery.progress(senderToken, target, winning.proposalId()).advice())
                        .isEqualTo(PimCatalogDiscovery.Advice.REFRESH_WORKING_CONTEXT);
                assertThat(discovery.working(senderToken, subject).target().familyVersion()).isEqualTo(result.familyVersion());
                winningKey = winning.equals(first) ? key : otherKey;
                winningCapacity = winning.equals(first) ? 500 : 510;
                assertThat(result.familyVersion()).isGreaterThan(target.familyVersion());
                assertThat(commands.promote(token, winning, winningKey)).isEqualTo(result);
                assertThatThrownBy(() -> commands.promote(token, staleReview, winningKey)).isInstanceOf(ProposalConflict.class);
                assertThatThrownBy(() -> commands.promote(token, winning, UUID.randomUUID())).isInstanceOf(ProposalConflict.class);
                assertThatThrownBy(() -> commands.promote(token, staleReview, UUID.randomUUID())).isInstanceOf(ProposalConflict.class);

                var reimport = stage.stage(senderToken, new PostgresSupplierIntake.Submission(supplier, UUID.randomUUID(),
                        "SHARED", category, 1, evidence.id(), null, payload.replace("500", "600")));
                var candidate = service.propose(senderToken, reimport.id(), result.familyVersion(), 1);
                assertThat(candidate.status()).isEqualTo("PENDING_REVIEW");
                assertThat(discovery.working(senderToken, subject).values().get("capacity").value().toString())
                        .isEqualTo(Integer.toString(winningCapacity));

                var newTarget = new Target(target.familyId(), sku, category, result.familyVersion(), 1, 1);
                var staleSchema = approved(app, identity, sender, reviewer, newTarget, evidence, 500);
                schemas.publish(category, 1, definitions);
                assertThatThrownBy(() -> promotions(app, identity, promoter, staleSchema)
                        .promote(token, staleSchema, UUID.randomUUID())).isInstanceOf(ProposalConflict.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.outbox_event", Long.class)).isEqualTo(outbox);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.proposal_promotion", Long.class)).isEqualTo(1L);
            }
            try (var app = database.startApplication()) {
                assertThat(promotions(app, identity, promoter, winning).promote(token, winning, winningKey)).isEqualTo(result);
                var family = app.getBean(ProductLifecycleService.class).getProductById(winning.target().familyId());
                assertThat(family.getAttributes()).isEqualTo(initial);
                assertThat(family.getVariantBySku("PROMOTE-SKU").getAttributes().get("capacity"))
                        .isEqualTo(AttributeValue.ofNumber(winningCapacity, "mL"));
                assertThat(family.getVariantBySku("PROMOTE-SKU").getPublishedVersion()).isEqualTo(1);
                assertThat(family.getPublishedSnapshot()).isNull();
                assertThat(app.getBean(JdbcTemplate.class).queryForMap("""
                        SELECT actor_subject, review_id, assessment_id FROM catalog.proposal_promotion WHERE proposal_id = ?
                        """, winning.proposalId())).containsEntry("actor_subject", promoter.subject())
                        .containsEntry("review_id", winning.decisionId()).containsKey("assessment_id");
            }
        }
    }

    @Test
    void supplierReceiptReachesTwoImmutableReleasesWithAuthenticatedAuthority() throws Exception {
        runGovernedJourney(false);
    }

    @Test
    void governedJourneyDeliversAndRecoversTheCommittedEffects() throws Exception {
        runGovernedJourney(true);
    }

    private void runGovernedJourney(boolean verifyDelivery) throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (String script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "12-catalog-proposal-submissions.sql",
                    "13-catalog-proposal-review.sql", "14-catalog-evidence-read-failure.sql",
                    "17-catalog-proposal-confidence.sql", "18-catalog-proposal-review-fields.sql",
                    "19-catalog-supplier-intake.sql", "20-catalog-proposal-promotion.sql",
                    "21-catalog-recovery-outbox.sql", "22-catalog-recovery-relay.sql")) {
                database.applyScript(script);
            }
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("fixture", ActorType.MACHINE, "human", ActorType.HUMAN));
            var sender = new Actor(ISSUER, "journey-supplier", ActorType.MACHINE);
            var steward = new Actor(ISSUER, "journey-steward", ActorType.HUMAN);
            CatalogReleaseHistory.Release first;
            CatalogReleaseHistory.Release second;
            UUID familyId;
            UUID sku;
            var activation = new java.util.HashMap<SkuActivationEvidence.Target, SkuActivationEvidence.Assessment>();
            try (var issuer = new JourneyIdentityFixture(identity, ISSUER);
                 var app = database.startApplication(context -> {
                     TestPropertyValues.of("pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                             "pim.recovery.fact-outbox=true").applyTo(context);
                     context.getBeanFactory().registerSingleton("journeyActivation",
                             (SkuActivationEvidence) target -> java.util.Optional.ofNullable(activation.get(target)));
                 })) {
                var supplierBearer = issuer.token("fixture", sender.subject());
                var stewardBearer = issuer.token("human", steward.subject());
                var supplierToken = issuer.authenticate("Bearer " + supplierBearer);
                var stewardToken = issuer.authenticate("Bearer " + stewardBearer);
                var catalog = app.getBean(ProductLifecycleService.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("JOURNEY", "Journey fixture", "")).getId();
                schemas.publish(category, 0, Map.of("capacity",
                        new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of())));
                var rules = app.getBean(ComplianceRuleRepository.class);
                rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
                rules.save(new ComplianceRule("JOURNEY", "Journey", null, 20, RuleSeverity.BLOCKING,
                        RuleScope.of(List.of("JOURNEY"), List.of("VN"), List.of("ONLINE")), "true", "Fixture", true));

                var facts = Map.of("capacity", AttributeValue.ofNumber(350, "mL"));
                familyId = catalog.createDraftProduct(new CreateDraftProductCommand(
                        "JOURNEY", "Journey", "", category, facts, null)).getId();
                sku = UUID.randomUUID();
                var product = catalog.addVariant(familyId, readySku(sku, "JOURNEY-FIRST", false));
                var target = new Target(familyId, sku, category, product.getVersion(), 1, 1);
                var evidence = new Evidence(UUID.randomUUID(), "fixture", UUID.randomUUID());
                var proposalCommands = commands(app, identity, sender, target, evidence, target);
                assertThatThrownBy(() -> proposalCommands.submit(supplierToken,
                        new Request(UUID.randomUUID(), target, evidence.id(),
                                Map.of("protectedFlag", AttributeValue.ofBoolean(false)))))
                        .isInstanceOf(AccessDeniedException.class);

                var transaction = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var failures = app.getBean(PimCommandFailures.class);
                var intake = app.getBean(PostgresSupplierIntake.class);
                UUID supplier = UUID.randomUUID();
                var staging = new PimSupplierIntake(identity, failures, intake, schemas,
                        app.getBean(TaxonomyReleaseReadGuard.class), transaction, new ObjectMapper(),
                        Set.of(new PimSupplierIntake.Grant(sender, supplier, category, Set.of(evidence.id()))));
                String raw = """
                        {"attributes":{"capacity":{"value":500,"unit":"mL"}}}
                        """;
                var invalid = staging.stage(supplierToken, new PostgresSupplierIntake.Submission(supplier,
                        UUID.randomUUID(), "JOURNEY-ITEM", category, 1, evidence.id(), null, raw.replace("mL", "W")));
                assertThat(invalid.quarantine()).isEqualTo(PostgresSupplierIntake.Quarantine.SCHEMA);
                var receipt = staging.stage(supplierToken, new PostgresSupplierIntake.Submission(supplier,
                        UUID.randomUUID(), "JOURNEY-ITEM", category, 1, evidence.id(), null, raw));
                assertThat(receipt.quarantine()).isNull();
                var supplierProposals = new PimSupplierProposals(identity, failures, intake, proposalCommands, transaction,
                        Map.of(new PimSupplierProposals.Source(supplier, "JOURNEY-ITEM", category),
                                new PimSupplierProposals.Mapping(new PimSupplierProposals.Destination(familyId, sku),
                                        Set.of(sender))));
                var json = new ObjectMapper();
                UUID proposalId;
                try (var provider = new LoopbackProposalProvider(proposalCommands, null, null, supplierProposals,
                        null, issuer::authenticate)) {
                    var request = new LoopbackProposalProvider.SupplierProposal(receipt.id(), target.familyVersion(), 1);
                    assertThat(call(provider, "/supplier-proposal", "invalid-token", json, request).statusCode()).isEqualTo(401);
                    assertThat(call(provider, "/supplier-proposal", supplierBearer, json,
                            new LoopbackProposalProvider.SupplierProposal(invalid.id(), target.familyVersion(), 1))
                            .statusCode()).isEqualTo(403);
                    var accepted = call(provider, "/supplier-proposal", supplierBearer, json, request);
                    assertThat(accepted.statusCode()).isEqualTo(200);
                    proposalId = UUID.fromString(json.readTree(accepted.body()).path("id").asText());
                }

                var request = new PimProposalEvidence.Request(proposalId, target, evidence.id());
                var reads = new PimProposalEvidence(identity, app.getBean(PostgresProposalSubmissions.class),
                        transaction, Map.of(new PimProposalEvidence.Grant(steward, request), Set.of("capacity")));
                try (var provider = new LoopbackProposalProvider(null, reads, null, null, null, issuer::authenticate)) {
                    assertThat(call(provider, "/proposal-evidence", supplierBearer, json, request).statusCode()).isEqualTo(403);
                    var visible = call(provider, "/proposal-evidence", stewardBearer, json, request);
                    assertThat(visible.statusCode()).isEqualTo(200);
                    assertThat(json.readTree(visible.body()).path("runId").asText()).isEqualTo(receipt.id().toString());
                }
                var reviewed = approve(app, identity, steward, target, evidence, proposalId, stewardToken);
                var promote = promotions(app, identity, steward, reviewed);
                var promoted = promote.promote(stewardToken, reviewed, UUID.randomUUID());
                assertThat(promoted.familyVersion()).isGreaterThan(target.familyVersion());
                assertThatThrownBy(() -> proposalCommands.submit(supplierToken,
                        new Request(UUID.randomUUID(), target, evidence.id(), facts))).isInstanceOf(ProposalConflict.class);

                var history = app.getBean(CatalogReleaseHistory.class);
                var holds = app.getBean(ScopedHoldService.class);
                var holdScope = new ScopedHold.Scope(familyId, sku, null, "VN", "ONLINE");
                var holdActor = new ScopedHold.Actor(ISSUER, steward.subject());
                UUID holdId = UUID.randomUUID();
                holds.place(holdId, holdScope, "SAFETY", UUID.randomUUID(), holdActor);
                var jdbc = app.getBean(JdbcTemplate.class);
                jdbc.update("UPDATE catalog.product_variant SET gtin = ? WHERE id = ?", "012345678905", sku);
                jdbc.update("""
                        INSERT INTO catalog.financial_attribute_history
                        (sku, uom_tier, length_cm, width_cm, height_cm, gross_weight_kg, tax_band, customs_hsn_code, effective_from)
                        VALUES ('JOURNEY-FIRST', 'EACH', 1, 1, 1, 1, 'DEMO', '1234', NOW() - INTERVAL '1 day')
                        """);
                catalog.submitSkuForReview(familyId, "JOURNEY-FIRST");
                catalog.enrichProduct(familyId, Map.of("en", "First release"), facts);
                var approved = catalog.approveProduct(familyId);
                var assetId = approved.getVariantBySku("JOURNEY-FIRST").getDigitalAssets().get(0).getId();
                activation.put(new SkuActivationEvidence.Target(familyId, sku, approved.getVersion(),
                        approved.getRevisionNumber(), "VN", "ONLINE"), new SkuActivationEvidence.Assessment(95, false, assetId));
                var publish = new PimReleaseCommands(identity, failures, catalog,
                        Set.of(new PimReleaseCommands.Grant(new Publisher(ISSUER, steward.subject()), familyId, "VN", "ONLINE")));
                assertThatThrownBy(() -> publish.publish(supplierToken, familyId, "VN", "ONLINE"))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> publish.publish(stewardToken, familyId, "VN", "ONLINE"))
                        .isInstanceOf(DomainException.class);
                assertThat(history.find(familyId, 1)).isEmpty();
                holds.clear(holdId, holdScope, 1, UUID.randomUUID(), holdActor);
                first = publish.publish(stewardToken, familyId, "VN", "ONLINE");
                assertThat(first.payload().at("/members/0/attributes/capacity/value").asInt()).isEqualTo(500);

                catalog.startDraftRevision(familyId);
                UUID newSku = UUID.randomUUID();
                catalog.addVariant(familyId, readySku(newSku, "JOURNEY-SECOND", true));
                catalog.enrichProduct(familyId, Map.of("en", "Second release"), facts);
                catalog.approveProduct(familyId);
                second = publish.publish(stewardToken, familyId, "VN", "ONLINE");
                assertThat(second.version()).isEqualTo(2);
                var memberIds = new java.util.ArrayList<String>();
                second.payload().path("members").forEach(member -> memberIds.add(member.path("id").asText()));
                assertThat(memberIds).containsExactlyInAnyOrder(sku.toString(), newSku.toString());
                assertThat(history.find(familyId, 1)).contains(first);
                assertThat(jdbc.queryForList("""
                        SELECT envelope->>'type' FROM catalog.recovery_fact_outbox
                        WHERE family_id = ? ORDER BY sequence
                        """, String.class, familyId)).containsExactly(
                        "RestrictionChanged", "RestrictionChanged", "ReleasePublished", "ReleasePublished");
                assertThat(jdbc.queryForList("""
                        SELECT envelope->'data'->>'releaseId' FROM catalog.recovery_fact_outbox
                        WHERE family_id = ? AND envelope->>'type' = 'ReleasePublished' ORDER BY sequence
                        """, String.class, familyId)).containsExactly(first.id().toString(), second.id().toString());
                CommandFailureAssertions.assertRecorded(app, "RELEASE_PUBLISH");
                CommandFailureAssertions.assertRecorded(app, "PROPOSAL_SUBMIT");
            }
            try (var app = database.startApplication()) {
                var history = app.getBean(CatalogReleaseHistory.class);
                assertThat(history.find(familyId, 1)).contains(first);
                assertThat(history.current(familyId, "VN", "ONLINE")).contains(second);
            }
            if (verifyDelivery) {
                RecoveryChannelInboxIT.verifyGovernedJourneyDelivery(database, familyId, sku, second.id());
            }
        }
    }

    private static Variant readySku(UUID id, String code, boolean active) {
        return new Variant(id, code, code, BigDecimal.ONE, "USD",
                new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"),
                Map.of(), List.of(DigitalAsset.primaryImage("https://example.invalid/journey.png")), active);
    }

    private static java.util.Optional<PostgresProposalPromotions.Receipt> competingPromotion(
            PimProposalPromotions commands, JwtAuthenticationToken token, Reviewed reviewed, UUID key,
            CountDownLatch ready) throws InterruptedException {
        ready.countDown();
        if (!ready.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Second promotion did not start");
        }
        try {
            return java.util.Optional.of(commands.promote(token, reviewed, key));
        } catch (ProposalConflict stale) {
            return java.util.Optional.empty();
        }
    }

    private static Reviewed approved(ApplicationContext app, PimJwtIdentity identity, Actor sender, Actor reviewer,
                                     Target target, Evidence evidence, int capacity) {
        var proposal = commands(app, identity, sender, target, evidence, target)
                .submit(authenticated(identity, sender.subject()), new Request(UUID.randomUUID(), target, evidence.id(),
                        Map.of("capacity", AttributeValue.ofNumber(capacity, "mL"))));
        return approve(app, identity, reviewer, target, evidence, proposal.id());
    }

    private static Reviewed approve(ApplicationContext app, PimJwtIdentity identity, Actor reviewer,
                                    Target target, Evidence evidence, UUID proposalId) {
        return approve(app, identity, reviewer, target, evidence, proposalId,
                authenticated(identity, "human", reviewer.subject()));
    }

    private static Reviewed approve(ApplicationContext app, PimJwtIdentity identity, Actor reviewer,
                                    Target target, Evidence evidence, UUID proposalId, JwtAuthenticationToken token) {
        var request = new PimProposalReviews.Request(proposalId, target, evidence.id(), Outcome.APPROVED);
        var reviews = new PimProposalReviews(identity, app.getBean(PimCommandFailures.class),
                app.getBean(ProductLifecycleService.class), app.getBean(CategorySchemaService.class),
                app.getBean(TaxonomyReleaseReadGuard.class), app.getBean(PostgresProposalSubmissions.class),
                new TransactionTemplate(app.getBean(PlatformTransactionManager.class)),
                Map.of(new PimProposalReviews.Grant(reviewer, request),
                        new PimProposalReviews.FieldPolicy("review-v1", Set.of("capacity"))));
        var review = reviews.decide(token, request);
        return new Reviewed(proposalId, review.id(), target, "VN", "ONLINE");
    }

    private static PimProposalPromotions promotions(ApplicationContext app, PimJwtIdentity identity,
                                                   Actor actor, Reviewed... reviewed) {
        var grants = new java.util.HashMap<PimProposalPromotions.Grant, String>();
        for (Reviewed request : reviewed) {
            grants.put(new PimProposalPromotions.Grant(actor, request), "promotion-v1");
        }
        return new PimProposalPromotions(identity, app.getBean(PimCommandFailures.class),
                app.getBean(PostgresProposalPromotions.class), app.getBean(ProductRepository.class),
                app.getBean(CategorySchemaService.class), app.getBean(TaxonomyReleaseReadGuard.class),
                app.getBean(ScopedPolicyPort.class), new TransactionTemplate(app.getBean(PlatformTransactionManager.class)), grants);
    }

    private static void verifySemanticProposalAdapter(LoopbackProposalProvider provider, ObjectMapper json,
                                                       Request request, Receipt receipt) throws Exception {
        String runner = System.getProperty("pim.analytics.semanticProposal");
        if (runner == null) return;
        var process = new ProcessBuilder("node", runner, "--connected")
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            try (var stdin = process.getOutputStream()) {
                json.writeValue(stdin, Map.of("endpoint", provider.uri("/").toString(),
                        "request", request, "receipt", receipt));
            }
            assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        String executor = System.getProperty("pim.analytics.semanticExecutor");
        if (executor == null) return;
        var builder = new ProcessBuilder("bash", executor).inheritIO();
        builder.environment().put("PIM_SEMANTIC_PROPOSAL_INPUT", json.writeValueAsString(
                Map.of("endpoint", provider.uri("/").toString(), "request", request, "receipt", receipt)));
        var consumer = builder.start();
        try {
            assertThat(consumer.waitFor(90, TimeUnit.SECONDS)).isTrue();
            assertThat(consumer.exitValue()).isZero();
        } finally {
            if (consumer.isAlive()) consumer.destroyForcibly();
        }
    }

    private static HttpResponse<String> call(LoopbackProposalProvider provider, String path, String credential,
                                             ObjectMapper json, Object body) throws Exception {
        var request = HttpRequest.newBuilder(provider.uri(path)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (credential != null) {
            request.header("Authorization", "Bearer " + credential);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static PimProposalCommands commands(org.springframework.context.ApplicationContext app, PimJwtIdentity identity,
                                                Actor actor, Target target, Evidence evidence, Target extraTarget,
                                                Evidence... additionalEvidence) {
        Set<Grant> grants = Set.copyOf(List.of(grant(actor, target), grant(actor, extraTarget)));
        var bindings = new java.util.HashSet<>(List.of(binding(actor, target, evidence), binding(actor, extraTarget, evidence)));
        for (var extra : additionalEvidence) bindings.add(binding(actor, target, extra));
        return new PimProposalCommands(identity, app.getBean(PimCommandFailures.class), app.getBean(ProductLifecycleService.class),
                app.getBean(CategorySchemaService.class), app.getBean(TaxonomyReleaseReadGuard.class),
                app.getBean(PostgresProposalSubmissions.class), new TransactionTemplate(app.getBean(PlatformTransactionManager.class)),
                grants, bindings);
    }

    private static Grant grant(Actor actor, Target target) {
        return new Grant(actor, target.familyId(), target.skuId(), target.categoryId(), Set.of("capacity", "finish"));
    }

    private static EvidenceBinding binding(Actor actor, Target target, Evidence evidence) {
        return new EvidenceBinding(actor, target.familyId(), target.skuId(), evidence);
    }

    private static JwtAuthenticationToken authenticated(PimJwtIdentity identity, String subject) {
        return authenticated(identity, "fixture", subject);
    }

    private static JwtAuthenticationToken authenticated(PimJwtIdentity identity, String client, String subject) {
        var jwt = Jwt.withTokenValue("verified-fixture").header("alg", "RS256")
                .issuer(ISSUER).subject(subject).claim("azp", client).build();
        return (JwtAuthenticationToken) identity.authenticationConverter().convert(jwt);
    }
}
