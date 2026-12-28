package com.retail.pim.bootstrap;

import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Outcome;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimReleaseCommands;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import com.retail.pim.catalog.application.commands.PublishProductCommand;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.application.services.VariantRevisionService;
import com.retail.pim.catalog.domain.enums.RevisionState;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold.Actor;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import java.util.Set;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.shared.exceptions.DomainException;
import org.springframework.boot.test.util.TestPropertyValues;
import java.math.BigDecimal;
import com.retail.pim.catalog.application.services.ScopedPolicyChecks;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.model.VariantRevision;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.repository.VariantRevisionRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.model.compliance.ComplianceRule;
import com.retail.pim.taxonomy.domain.model.compliance.RuleScope;
import com.retail.pim.taxonomy.domain.model.compliance.RuleSeverity;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopedPolicyAssessmentIT {
    @Test
    void revisionAndReleasePreflightsSharePolicyAndPersistDistinctSubjects() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("07-scoped-policy-assessment.sql");
            database.applyScript("09-release-eligibility-evidence.sql");
            try (var app = database.startApplication()) {
                var rules = app.getBean(ComplianceRuleRepository.class);
                rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("POLICY-IT", "Policy fixture", "")).getId();
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, "attributes['approved'].asBoolean() == true"));
                rules.save(rule("ADVICE", RuleSeverity.WARNING, "attributes['approved'].asBoolean() == false"));
                var products = app.getBean(ProductRepository.class);
                var revisions = app.getBean(VariantRevisionRepository.class);
                var family = ProductFamily.createDraft("POLICY-FAMILY", "Fixture family", null, category,
                        Map.of("approved", AttributeValue.ofBoolean(true)));
                var sku = new Variant(UUID.randomUUID(), "POLICY-SKU", "Fixture SKU",
                        null, null, null, Map.of(), List.of(), true);
                family.addVariant(sku);
                var stored = products.save(family);
                var draft = VariantRevision.createWorkingCopy(sku.getId(), sku.getPublishedVersion());
                draft.updateRemediatedAttributes(Map.of("approved", AttributeValue.ofBoolean(true)));
                var revision = revisions.save(draft);

                var checks = app.getBean(ScopedPolicyChecks.class);
                var release = checks.assessFamilyRelease(stored.getId(), "VN", "ONLINE");
                var working = checks.assessRevision(revision.getId(), "vn", "online");
                assertThat(release.outcome()).isEqualTo(Outcome.PASS);
                assertThat(working.outcome()).isEqualTo(release.outcome());
                revision.updateRemediatedAttributes(Map.of("approved", AttributeValue.ofBoolean(false)));
                revisions.save(revision);
                assertThat(checks.assessRevision(revision.getId(), "VN", "ONLINE").outcome()).isEqualTo(Outcome.BLOCKED);
                revision.updateRemediatedAttributes(Map.of("approved", AttributeValue.ofBoolean(true)));
                revisions.save(revision);
                assertThat(checks.assessRevision(revision.getId(), "VN", "STORE").outcome()).isEqualTo(Outcome.UNAVAILABLE);
                assertThat(checks.assessFamilyRelease(stored.getId(), "GLOBAL", "ALL").outcome()).isEqualTo(Outcome.UNAVAILABLE);
                assertThat(new ScopedPolicyChecks(products, revisions, Optional.empty())
                        .assessFamilyRelease(stored.getId(), "VN", "ONLINE").outcome()).isEqualTo(Outcome.UNAVAILABLE);

                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForMap("""
                        SELECT subject_kind, subject_id, market, channel, content_version, rules->0->>'ruleId' AS first_rule
                        FROM compliance.scoped_policy_assessment WHERE id = ?
                        """, working.id())).containsEntry("subject_kind", "REVISION")
                        .containsEntry("subject_id", revision.getId()).containsEntry("market", "VN")
                        .containsEntry("channel", "ONLINE").containsEntry("content_version", stored.getVersion())
                        .containsEntry("first_rule", "ADVICE");
                assertThat(jdbc.queryForObject("SELECT subject_id FROM compliance.scoped_policy_assessment WHERE id = ?",
                        UUID.class, release.id())).isEqualTo(stored.getId());

                rules.save(rule("UNCERTAIN", RuleSeverity.WARNING, "attributes["));
                assertThat(checks.assessRevision(revision.getId(), "VN", "ONLINE").outcome()).isEqualTo(Outcome.UNAVAILABLE);
                rules.deleteById("UNCERTAIN");
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, "attributes['approved'].asBoolean() == false"));
                assertThat(checks.assessFamilyRelease(stored.getId(), "VN", "ONLINE").outcome()).isEqualTo(Outcome.BLOCKED);
            }
        }
    }

    @Test
    void guardedCommandsAssessOnlyReleaseCandidatesAndLeaveReviewPending() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("06-scoped-compliance-holds.sql");
            database.applyScript("08-category-schema-versions.sql");
            database.applyScript("07-scoped-policy-assessment.sql");
            database.applyScript("09-release-eligibility-evidence.sql");
            database.applyScript("10-catalog-release-history.sql");
            UUID familyId;
            CatalogReleaseHistory.Release first;
            CatalogReleaseHistory.Release second;
            try (var app = database.startApplication(context -> TestPropertyValues.of(
                    "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true").applyTo(context))) {
                var rules = app.getBean(ComplianceRuleRepository.class);
                rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("POLICY-IT", "Policy fixture", "")).getId();
                String jsonRule = """
                        {"and":[{"==":[{"var":"approved"},true]},{"!=":[{"var":"approved"},false]}]}
                        """;
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, jsonRule));
                var catalog = app.getBean(ProductLifecycleService.class);
                var revisions = app.getBean(VariantRevisionService.class);
                var facts = Map.of("approved", AttributeValue.ofBoolean(true));
                familyId = catalog.createDraftProduct(new CreateDraftProductCommand(
                        "POLICY-COMMAND", "Fixture family", null, category, facts, null)).getId();
                var skuId = UUID.randomUUID();
                catalog.addVariant(familyId, new Variant(skuId, "POLICY-READY", "Ready SKU", BigDecimal.ONE, "USD",
                        new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"),
                        facts, List.of(DigitalAsset.primaryImage("https://example.invalid/fixture.png")), true));
                catalog.addVariant(familyId, new Variant(UUID.randomUUID(), "POLICY-EXCLUDED", "Draft SKU",
                        null, null, null, Map.of("approved", AttributeValue.ofBoolean(false)), List.of(), false));
                catalog.enrichProduct(familyId, Map.of("en", "Fixture description"), facts);
                catalog.approveProduct(familyId);
                UUID revisionId = revisions.createWorkingRevision("POLICY-READY").getId();
                assertThatThrownBy(() -> revisions.submitForReview(revisionId)).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> revisions.submitForScopedReview(revisionId, "VN", "STORE"))
                        .isInstanceOf(DomainException.class);
                revisions.updateWorkingRevision(revisionId, Map.of("approved", AttributeValue.ofBoolean(false)));
                assertThatThrownBy(() -> revisions.submitForScopedReview(revisionId, "VN", "ONLINE"))
                        .isInstanceOf(DomainException.class);
                revisions.updateWorkingRevision(revisionId, facts);
                assertThat(revisions.submitForScopedReview(revisionId, "VN", "ONLINE").getRevisionState())
                        .isEqualTo(RevisionState.IN_REVIEW);
                assertThatThrownBy(() -> revisions.promoteRevision(revisionId)).isInstanceOf(DomainException.class);
                var publish = new PublishProductCommand(familyId, "VN", "ONLINE", "fixture");
                assertThatThrownBy(() -> catalog.publishProduct(publish)).isInstanceOf(DomainException.class);
                var schemas = app.getBean(CategorySchemaService.class);
                var approvedDefinition = new Definition(Type.BOOLEAN, null, true, null, Set.of());
                var allowed = Map.of("approved", approvedDefinition);
                schemas.publish(category, 0, allowed);
                assertThatThrownBy(() -> catalog.publishProduct(new PublishProductCommand(familyId, "VN", "STORE", "fixture")))
                        .isInstanceOf(DomainException.class);
                rules.save(rule("UNSUPPORTED", RuleSeverity.WARNING, """
                        {"or":[true,{">":[1,0]}]}
                        """));
                assertThatThrownBy(() -> catalog.publishProduct(publish)).isInstanceOf(DomainException.class);
                assertThat(catalog.getProductById(familyId).getPublishedSnapshot()).isNull();
                rules.deleteById("UNSUPPORTED");
                var holds = app.getBean(ScopedHoldService.class);
                var scope = new Scope(familyId, skuId, null, "VN", "ONLINE");
                var actor = new Actor("https://fixture.example.invalid", "steward");
                UUID hold = UUID.randomUUID();
                UUID otherHold = UUID.randomUUID();
                holds.place(hold, scope, "SAFETY", UUID.randomUUID(), actor);
                holds.place(otherHold, scope, "SAFETY", UUID.randomUUID(), actor);
                holds.clear(hold, scope, 1, UUID.randomUUID(), actor);
                assertThatThrownBy(() -> catalog.publishProduct(publish)).isInstanceOf(DomainException.class);
                holds.clear(otherHold, scope, 1, UUID.randomUUID(), actor);
                schemas.publish(category, 1, Map.of("approved", approvedDefinition, "extra", approvedDefinition));
                assertThatThrownBy(() -> catalog.publishProduct(publish)).isInstanceOf(DomainException.class);
                assertThat(catalog.getProductById(familyId).getPublishedSnapshot()).isNull();
                schemas.publish(category, 2, allowed);
                var checks = app.getBean(ScopedPolicyChecks.class);
                assertThat(checks.assessFamilyRelease(familyId, "VN", "ONLINE").outcome()).isEqualTo(Outcome.PASS);
                long unchanged = catalog.getProductById(familyId).getVersion();
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, "false"));
                assertThat(catalog.getProductById(familyId).getVersion()).isEqualTo(unchanged);
                assertThatThrownBy(() -> catalog.publishProduct(publish)).isInstanceOf(DomainException.class);
                assertThat(catalog.getProductById(familyId).getPublishedSnapshot()).isNull();
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, jsonRule));

                var transaction = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var executor = Executors.newFixedThreadPool(2);
                String issuer = "https://fixture.example.invalid";
                var publisher = new Publisher(issuer, "publisher");
                var identity = new PimJwtIdentity(issuer, "pim", Map.of(
                        "publisher-ui", PimJwtIdentity.ActorType.HUMAN, "agent", PimJwtIdentity.ActorType.MACHINE));
                var commands = new PimReleaseCommands(identity, app.getBean(PimCommandFailures.class), catalog,
                        Set.of(new PimReleaseCommands.Grant(publisher, familyId, "VN", "ONLINE")));
                var token = publisherToken(issuer, "publisher-ui");
                assertThatThrownBy(() -> commands.publish(publisherToken(issuer, "agent"), familyId, "VN", "ONLINE"))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.publish(token, familyId, "VN", "STORE"))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.publish(token, UUID.randomUUID(), "VN", "ONLINE"))
                        .isInstanceOf(AccessDeniedException.class);
                CommandFailureAssertions.assertRecorded(app, "RELEASE_PUBLISH");
                var releases = app.getBean(CatalogReleaseHistory.class);
                assertThat(releases.find(familyId, 1)).isEmpty();
                transaction.executeWithoutResult(status -> {
                    commands.publish(token, familyId, "VN", "ONLINE");
                    assertThat(releases.find(familyId, 1)).isPresent();
                    status.setRollbackOnly();
                });
                assertThat(releases.find(familyId, 1)).isEmpty();
                assertThat(catalog.getProductById(familyId).getPublishedSnapshot()).isNull();
                var releaseSnapshot = new java.util.concurrent.atomic.AtomicReference<Map<String, Object>>();
                try {
                    var started = new CountDownLatch(2);
                    var update = transaction.execute(status -> {
                        commands.publish(token, familyId, "VN", "ONLINE");
                        releaseSnapshot.set(catalog.getProductById(familyId).getPublishedSnapshot());
                        var competing = executor.submit(() -> {
                            started.countDown();
                            return rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, "false"));
                        });
                        var schemaEdit = executor.submit(() -> {
                            started.countDown();
                            return schemas.publish(category, 3, Map.of("approved", approvedDefinition, "extra", approvedDefinition));
                        });
                        org.assertj.core.api.Assertions.assertThatCode(() ->
                                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()).doesNotThrowAnyException();
                        assertThatThrownBy(() -> competing.get(250, TimeUnit.MILLISECONDS))
                                .isInstanceOf(TimeoutException.class);
                        assertThatThrownBy(() -> schemaEdit.get(250, TimeUnit.MILLISECONDS))
                                .isInstanceOf(TimeoutException.class);
                        return List.of(competing, schemaEdit);
                    });
                    for (var write : update) {
                        write.get(10, TimeUnit.SECONDS);
                    }
                } finally {
                    executor.shutdownNow();
                }
                assertThat(checks.assessFamilyRelease(familyId, "VN", "ONLINE").outcome()).isEqualTo(Outcome.BLOCKED);
                assertThat(catalog.getProductById(familyId).getPublishedSnapshot()).isEqualTo(releaseSnapshot.get());
                rules.save(rule("REQUIRED", RuleSeverity.BLOCKING, jsonRule));
                var published = catalog.getProductById(familyId);
                assertThat(published.getPublishedSnapshot().get("publishedSkus")).isEqualTo(List.of("POLICY-READY"));

                var jdbc = app.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForList("""
                        SELECT subject_id FROM compliance.scoped_policy_assessment
                        WHERE family_id = ? AND subject_kind = 'RELEASE' AND outcome = 'PASS'
                          AND sku_id = subject_id AND sku_version IS NOT NULL
                          AND schema_version = 3 AND release_policy->0->>'id' = 'REQUIRED'
                          AND (SELECT count(*) FROM jsonb_array_elements(hold_versions) entry
                               WHERE entry->>'version' = '2' AND entry->>'id' IN (?, ?)) = 2
                        """, UUID.class, familyId, hold.toString(), otherHold.toString())).containsExactly(skuId);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM compliance.scoped_policy_assessment
                        WHERE subject_id = ? AND subject_kind = 'REVISION' AND outcome = 'PASS'
                        """, Long.class, revisionId)).isEqualTo(1L);
                measurePolicyScan(checks, familyId, 1);
                for (int index = 0; index < 100; index++) {
                    rules.save(rule("SCAN-" + index, RuleSeverity.INFO, jsonRule));
                }
                measurePolicyScan(checks, familyId, 101);

                first = releases.current(familyId, "VN", "ONLINE").orElseThrow();
                assertThat(first.version()).isEqualTo(1);
                assertThat(first.schemaVersion()).isEqualTo(3);
                assertThat(first.publisherIssuer()).isEqualTo(issuer);
                assertThat(first.publisherSubject()).isEqualTo("publisher");
                var members = first.payload().path("members");
                assertThat(members.size()).isEqualTo(1);
                assertThat(members.get(0).path("id").asText()).isEqualTo(skuId.toString());
                assertThat(members.get(0).path("revision").longValue())
                        .isEqualTo(published.getVariantBySku("POLICY-READY").getPublishedVersion());
                assertThat(members.get(0).path("attributes").path("approved").path("value").booleanValue()).isTrue();
                UUID decisionId = UUID.fromString(members.get(0).path("decisionId").asText());
                assertThat(jdbc.queryForObject("SELECT schema_version FROM compliance.scoped_policy_assessment WHERE id = ?",
                        Long.class, decisionId)).isEqualTo(first.schemaVersion());

                catalog.startDraftRevision(familyId);
                var addedSku = UUID.randomUUID();
                catalog.addVariant(familyId, new Variant(addedSku, "POLICY-NEW", "New SKU", BigDecimal.TEN, "USD",
                        new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"),
                        facts, List.of(DigitalAsset.primaryImage("https://example.invalid/next.png")), true));
                catalog.enrichProduct(familyId, Map.of("en", "Next release description"), facts);
                assertThat(releases.current(familyId, "VN", "ONLINE")).contains(first);
                catalog.approveProduct(familyId);
                schemas.publish(category, 4, allowed);
                second = commands.publish(token, familyId, "VN", "ONLINE");
                assertThat(second.version()).isEqualTo(2);
                assertThat(second.schemaVersion()).isEqualTo(5);
                assertThat(second.payload().path("members")).extracting(item -> item.path("id").asText())
                        .containsExactlyInAnyOrder(skuId.toString(), addedSku.toString());
                assertThat(second.payload().path("localizedDescriptions").path("en").asText())
                        .isEqualTo("Next release description");
                assertThat(releases.find(familyId, 1)).contains(first);
            }
            try (var app = database.startApplication()) {
                var releases = app.getBean(CatalogReleaseHistory.class);
                assertThat(releases.find(familyId, 1)).contains(first);
                assertThat(releases.current(familyId, "VN", "ONLINE")).contains(second);
                assertThat(releases.find(familyId, 3)).isEmpty();
            }
        }
    }

    private static JwtAuthenticationToken publisherToken(String issuer, String client) {
        var jwt = Jwt.withTokenValue("verified-fixture").header("alg", "RS256")
                .claim("iss", issuer).subject("publisher").claim("azp", client).build();
        return new JwtAuthenticationToken(jwt, AuthorityUtils.NO_AUTHORITIES);
    }

    private static void measurePolicyScan(ScopedPolicyChecks checks, UUID familyId, int ruleCount) {
        assertThat(checks.assessFamilyRelease(familyId, "VN", "ONLINE").outcome()).isEqualTo(Outcome.PASS);
        long start = System.nanoTime();
        for (int run = 0; run < 10; run++) {
            assertThat(checks.assessFamilyRelease(familyId, "VN", "ONLINE").outcome()).isEqualTo(Outcome.PASS);
        }
        System.out.printf("Scoped policy lab: %d rules, 10 assessments in %.1f ms%n",
                ruleCount, (System.nanoTime() - start) / 1_000_000.0);
    }

    private static ComplianceRule rule(String id, RuleSeverity severity, String expression) {
        return new ComplianceRule(id, id, null, severity == RuleSeverity.WARNING ? 10 : 20, severity,
                RuleScope.of(List.of("POLICY-IT"), List.of("VN"), List.of("ONLINE")),
                expression, id, true);
    }
}
