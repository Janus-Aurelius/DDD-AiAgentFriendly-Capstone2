package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimDraftCommands;
import com.retail.pim.bootstrap.security.PimSupplierIntake;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.security.PimProposalCommands;
import com.retail.pim.bootstrap.security.PimProposalEvidence;
import com.retail.pim.bootstrap.security.PimProposalReviews;
import com.retail.pim.bootstrap.security.PimProposalCommands.EvidenceBinding;
import com.retail.pim.bootstrap.security.PimProposalCommands.Grant;
import com.retail.pim.bootstrap.security.PimProposalCommands.Request;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.infrastructure.persistence.PostgresSupplierIntake;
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
                var commands = commands(app, identity, actor, target, bound, mismatchedSku);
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
                accepted = reviews.decide(reviewToken, approve);
                rejected = reviews.decide(reviewToken, reject);
                var viewRequest = new PimProposalEvidence.Request(proposalId, target, evidence.id());
                var evidenceReads = new PimProposalEvidence(identity, app.getBean(PostgresProposalSubmissions.class), tx,
                        Map.of(new PimProposalEvidence.Grant(reviewer, viewRequest), Set.of("capacity")));
                var reviewed = evidenceReads.read(reviewToken, viewRequest);
                assertThat(reviewed.status()).isEqualTo("APPROVED");
                assertThat(reviewed.confidence()).isNull();
                assertThatThrownBy(() -> reviews.decide(reviewToken, approve))
                        .isInstanceOf(DomainException.class).hasMessage("Proposal already has a review decision");
                schemas.publish(category, 1, definitions);
                assertThatThrownBy(() -> reviews.decide(reviewToken, stale))
                        .isInstanceOf(DomainException.class).hasMessage("Proposal review target changed");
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

    private static PimProposalCommands commands(org.springframework.context.ApplicationContext app, PimJwtIdentity identity,
                                                Actor actor, Target target, Evidence evidence, Target extraTarget) {
        Set<Grant> grants = Set.copyOf(List.of(grant(actor, target), grant(actor, extraTarget)));
        Set<EvidenceBinding> bindings = Set.copyOf(List.of(binding(actor, target, evidence), binding(actor, extraTarget, evidence)));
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
