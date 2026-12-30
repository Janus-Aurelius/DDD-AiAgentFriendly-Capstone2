package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.ChannelPublicationLab;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Feedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Outcome;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Result;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Status;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChannelPublicationLabIT {
    private static final String ISSUER = "https://channel-lab.example.invalid";
    static final String ORCHARD = "synthetic-orchard";
    static final String HARBOR = "synthetic-harbor";
    static final Actor SENDER = machine("synthetic-publisher");
    static final Actor ORCHARD_REPORTER = machine("synthetic-orchard-reporter");
    static final Actor HARBOR_REPORTER = machine("synthetic-harbor-reporter");
    static final Actor READER = machine("synthetic-channel-reader");
    static final PimJwtIdentity IDENTITY = new PimJwtIdentity(ISSUER, "pim", Map.of("channel-lab", ActorType.MACHINE));
    static final Map<String, AttributeValue> FIELDS = Map.of("approved", AttributeValue.ofBoolean(true));

    @Test
    void correlatesFeedbackAcrossDestinationsAttemptsReleasesAndRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (String script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "21-catalog-recovery-outbox.sql",
                    "23-syndication-recovery-inbox.sql", "28-syndication-publication-feedback.sql")) {
                database.applyScript(script);
            }
            var first = UUID.randomUUID();
            var second = UUID.randomUUID();
            var third = UUID.randomUUID();
            var retry = UUID.randomUUID();
            var evidenceId = UUID.randomUUID();
            var receivedAt = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            var reader = token(READER);
            var sender = token(SENDER);
            var orchard = token(ORCHARD_REPORTER);
            var harbor = token(HARBOR_REPORTER);
            var successful = feedback(retry, Outcome.ACCEPTED, evidenceId, receivedAt);
            Target target;
            try (var app = database.startApplication(context -> TestPropertyValues.of(
                    "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                    "pim.recovery.fact-outbox=true").applyTo(context))) {
                var category = app.getBean(CategoryRepository.class)
                        .save(CategoryNode.createRoot("CHANNEL-LAB", "Synthetic channel", "")).getId();
                app.getBean(CategorySchemaService.class).publish(category, 0,
                        Map.of("approved", new Definition(Type.BOOLEAN, null, true, null, Set.of())));
                app.getBean(ComplianceRuleRepository.class).save(new ComplianceRule("CHANNEL-LAB", "Lab approval",
                        null, 20, RuleSeverity.BLOCKING, RuleScope.of(List.of("CHANNEL-LAB"), List.of("VN"),
                        List.of("ONLINE")), "{\"==\":[{\"var\":\"approved\"},true]}", "Approval required", true));
                var catalog = app.getBean(ProductLifecycleService.class);
                var family = catalog.createDraftProduct(new CreateDraftProductCommand("CHANNEL-ITEM", "Synthetic item",
                        "", category, FIELDS, null));
                var sku = UUID.randomUUID();
                catalog.addVariant(family.getId(), new Variant(sku, "CHANNEL-SKU", "Synthetic SKU", BigDecimal.ONE, "USD",
                        new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"), FIELDS,
                        List.of(DigitalAsset.primaryImage("https://example.invalid/channel.png")), true));
                target = new Target(family.getId(), sku);
                var lab = assembly(app, target, evidenceId);
                var v1 = publish(app, catalog, target, 1);
                var original = lab.submit(sender, ORCHARD, target, v1.id(), v1.version(), first);
                assertThat(original.releaseEventId()).isNotNull();
                assertThat(lab.submit(sender, ORCHARD, target, v1.id(), v1.version(), first)).isEqualTo(original);
                assertThat(lab.submit(sender, HARBOR, target, v1.id(), v1.version(), first).listingLocale()).isEqualTo("en");
                assertThatThrownBy(() -> lab.receive(harbor, ORCHARD, feedback(first, Outcome.ACCEPTED, evidenceId, receivedAt)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> lab.receive(orchard, ORCHARD, feedback(first, Outcome.ACCEPTED, UUID.randomUUID(), receivedAt)))
                        .isInstanceOf(DomainException.class);
                assertThat(lab.receive(orchard, ORCHARD, feedback(first, Outcome.ACCEPTED, evidenceId, receivedAt)))
                        .isEqualTo(Result.RECORDED);
                assertThat(lab.receive(harbor, HARBOR, feedback(first, Outcome.REJECTED, evidenceId, receivedAt)))
                        .isEqualTo(Result.RECORDED);
                assertThat(lab.current(reader, ORCHARD, target)).contains(Status.ACCEPTED);
                assertThat(lab.current(reader, HARBOR, target)).contains(Status.REJECTED);

                var v2 = publish(app, catalog, target, 2);
                assertThat(lab.current(reader, ORCHARD, target)).isEmpty();
                assertThatThrownBy(() -> lab.submit(sender, ORCHARD, target, v2.id(), v2.version(), first))
                        .isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> lab.submit(sender, ORCHARD, target, v2.id(), 3, UUID.randomUUID()))
                        .isInstanceOf(DomainException.class);
                var early = feedback(second, Outcome.ACCEPTED, evidenceId, receivedAt);
                assertThat(lab.receive(orchard, ORCHARD, early)).isEqualTo(Result.UNMATCHED);
                lab.submit(sender, ORCHARD, target, v2.id(), v2.version(), second);
                assertThat(lab.receive(orchard, ORCHARD, early)).isEqualTo(Result.DUPLICATE);
                assertThat(lab.current(reader, ORCHARD, target)).contains(Status.PENDING);

                var v3 = publish(app, catalog, target, 3);
                lab.submit(sender, ORCHARD, target, v3.id(), v3.version(), third);
                lab.submit(sender, ORCHARD, target, v3.id(), v3.version(), retry);
                assertThat(lab.receive(orchard, ORCHARD, successful)).isEqualTo(Result.RECORDED);
                assertThat(lab.receive(orchard, ORCHARD, successful)).isEqualTo(Result.DUPLICATE);
                assertThat(lab.receive(orchard, ORCHARD, feedback(third, Outcome.REJECTED, evidenceId, receivedAt)))
                        .isEqualTo(Result.RECORDED);
                assertThat(lab.receive(orchard, ORCHARD, feedback(third, Outcome.ACCEPTED, evidenceId, receivedAt.minusMinutes(1))))
                        .isEqualTo(Result.CONFLICT);
                assertThat(lab.receive(orchard, ORCHARD, feedback(first, Outcome.REJECTED, evidenceId, receivedAt.plusMinutes(1))))
                        .isEqualTo(Result.CONFLICT);
                assertThat(lab.history(reader, ORCHARD, third).orElseThrow().status()).isEqualTo(Status.CONFLICT);
                assertThat(lab.current(reader, ORCHARD, target)).contains(Status.ACCEPTED);
                assertThat(lab.current(reader, HARBOR, target)).isEmpty();
                assertThat(app.getBean(CatalogReleaseHistory.class).current(target.familyId(), "VN", "ONLINE"))
                        .contains(v3);

                app.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(target.familyId(), target.skuId(), null, "VN", "ONLINE"),
                        "Synthetic post-acknowledgement hold", UUID.randomUUID(), new ScopedHold.Actor(ISSUER, "steward"));
                assertThat(lab.current(reader, ORCHARD, target)).isEmpty();
                assertThat(lab.history(reader, ORCHARD, retry).orElseThrow().status()).isEqualTo(Status.ACCEPTED);
                assertThatThrownBy(() -> lab.submit(sender, ORCHARD, target, v3.id(), v3.version(), UUID.randomUUID()))
                        .isInstanceOf(DomainException.class);
            }
            try (var restarted = database.startApplication()) {
                var lab = assembly(restarted, target, evidenceId);
                assertThat(lab.receive(orchard, ORCHARD, successful)).isEqualTo(Result.DUPLICATE);
                var history = lab.history(reader, ORCHARD, retry).orElseThrow();
                assertThat(history.attempt().releaseVersion()).isEqualTo(3);
                assertThat(history.receipts()).hasSize(1);
                assertThat(history.receipts().get(0).subject()).isEqualTo(ORCHARD_REPORTER.subject());
                assertThat(lab.history(reader, ORCHARD, second).orElseThrow().status()).isEqualTo(Status.PENDING);
                assertThat(lab.current(reader, ORCHARD, target)).isEmpty();
            }
        }
    }

    static Release publish(ApplicationContext app, ProductLifecycleService catalog, Target target, int sequence) {
        if (sequence > 1) {
            catalog.startDraftRevision(target.familyId());
        }
        catalog.enrichProduct(target.familyId(), Map.of("en", "Synthetic release " + sequence), FIELDS);
        catalog.approveProduct(target.familyId());
        var release = catalog.publishReviewed(target.familyId(), "VN", "ONLINE", new Publisher(ISSUER, SENDER.subject()));
        String envelope = app.getBean(JdbcTemplate.class).queryForObject("""
                SELECT envelope::text FROM catalog.recovery_fact_outbox WHERE family_id = ? AND sequence = ?
                """, String.class, target.familyId(), sequence);
        assertThat(app.getBean(RecoveryChannelInbox.class).accept(new ConsumerRecord<>(RecoveryChannelInbox.TOPIC,
                0, sequence, target.familyId().toString(), envelope))).isEqualTo(RecoveryChannelInbox.Result.APPLIED);
        return release;
    }

    static ChannelPublicationLab assembly(ApplicationContext app, Target target, UUID evidence) {
        return new ChannelPublicationLab(IDENTITY, app.getBean(CatalogReleaseHistory.class),
                app.getBean(CatalogRecoveryJournal.class),
                ScopedPolicyAssessmentIT.availability(app, Set.of(target)),
                new PostgresPublicationFeedback(app.getBean(JdbcTemplate.class)), app.getBean(ObjectMapper.class),
                app.getBean(PlatformTransactionManager.class), Map.of(
                        ORCHARD, destination("orchard-v1", "vi", ORCHARD_REPORTER, target, evidence),
                        HARBOR, destination("harbor-v1", "en", HARBOR_REPORTER, target, evidence)));
    }

    private static ChannelPublicationLab.Destination destination(String version, String locale, Actor reporter,
                                                                  Target target, UUID evidence) {
        return new ChannelPublicationLab.Destination(version, locale, Set.of(target), Set.of(SENDER), Set.of(reporter),
                Set.of(READER), Set.of(evidence), Set.of("SYNTHETIC_ACCEPT", "SYNTHETIC_REJECT"));
    }

    static Feedback feedback(UUID request, Outcome outcome, UUID evidence, OffsetDateTime occurredAt) {
        return new Feedback(request, UUID.randomUUID(), outcome,
                outcome == Outcome.ACCEPTED ? "SYNTHETIC_ACCEPT" : "SYNTHETIC_REJECT", evidence, occurredAt);
    }

    static Actor machine(String subject) {
        return new Actor(ISSUER, subject, ActorType.MACHINE);
    }

    static JwtAuthenticationToken token(Actor actor) {
        return (JwtAuthenticationToken) IDENTITY.authenticationConverter().convert(
                Jwt.withTokenValue("synthetic-channel").header("alg", "RS256").issuer(ISSUER)
                        .subject(actor.subject()).claim("azp", "channel-lab").build());
    }
}
