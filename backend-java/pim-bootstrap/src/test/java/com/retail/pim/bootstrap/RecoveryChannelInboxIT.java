package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold;
import java.util.Set;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.syndication.infrastructure.database.RecoveryProjectionRebuild;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.retail.pim.syndication.application.projections.RecoveryChannelProjection;
import com.retail.pim.syndication.application.projections.RecoveryChannelProjection.State;
import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;

import static com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox.GROUP;
import static com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox.TOPIC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecoveryChannelInboxIT {
    @Test
    void rollsBackUnknownFailuresAndRedrivesTheOriginalBrokerOffset() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("23-syndication-recovery-inbox.sql");
            var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
            broker.afterPropertiesSet();
            try (var app = database.startApplication(context -> TestPropertyValues.of(
                    "pim.recovery.channel-consumer=true", "pim.recovery.channel-consumer-start=false",
                    "spring.kafka.consumer.auto-offset-reset=earliest",
                    "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context));
                 var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var inbox = app.getBean(RecoveryChannelInbox.class);
                var listener = app.getBean(KafkaListenerEndpointRegistry.class).getListenerContainer("pimRecoveryChannel");
                @SuppressWarnings("unchecked")
                var kafka = (KafkaTemplate<String, String>) app.getBean(KafkaTemplate.class);
                var partition = new TopicPartition(TOPIC, 0);
                UUID family = UUID.randomUUID();
                String key = family.toString();
                UUID event = UUID.randomUUID();
                String first = retirement(family, event, 1);
                jdbc.execute("CREATE SEQUENCE syndication.fixture_effect_attempt");
                jdbc.execute("""
                        ALTER TABLE syndication.recovery_effect
                        ADD CONSTRAINT fixture_write_failure CHECK (nextval('syndication.fixture_effect_attempt') < 0)
                        """);
                listener.start();
                kafka.send(TOPIC, key, first).get(10, TimeUnit.SECONDS);
                await(() -> jdbc.queryForObject("SELECT is_called FROM syndication.fixture_effect_attempt", Boolean.class));
                assertThat(offset(admin, partition)).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Long.class)).isZero();
                jdbc.execute("ALTER TABLE syndication.recovery_effect DROP CONSTRAINT fixture_write_failure");
                await(() -> offset(admin, partition) == 1L);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_effect", Long.class)).isEqualTo(1L);

                kafka.send(TOPIC, key, first).get(10, TimeUnit.SECONDS);
                kafka.send(TOPIC, key, retirement(family, UUID.randomUUID(), 3)).get(10, TimeUnit.SECONDS);
                kafka.send(TOPIC, key, retirement(family, UUID.randomUUID(), 2)).get(10, TimeUnit.SECONDS);
                await(() -> offset(admin, partition) == 4L);
                assertThat(inbox.requiresRecovery(family)).isTrue();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Long.class)).isEqualTo(2L);
                var stopped = new java.util.concurrent.CountDownLatch(1);
                listener.stop(stopped::countDown);
                assertThat(stopped.await(10, TimeUnit.SECONDS)).isTrue();
                admin.alterConsumerGroupOffsets(GROUP, Map.of(partition, new OffsetAndMetadata(2)))
                        .all().get(10, TimeUnit.SECONDS);
                listener.start();
                await(() -> offset(admin, partition) == 4L);
                assertThat(inbox.requiresRecovery(family)).isFalse();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Long.class)).isEqualTo(3L);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_effect", Long.class)).isEqualTo(3L);

                kafka.send(TOPIC, key, retirement(family, event, 4)).get(10, TimeUnit.SECONDS);
                kafka.send(TOPIC, key, "{").get(10, TimeUnit.SECONDS);
                await(() -> offset(admin, partition) == 6L);
                assertThat(inbox.requiresRecovery(family)).isTrue();
                assertThat(jdbc.queryForList("""
                        SELECT reason FROM syndication.recovery_quarantine ORDER BY broker_offset
                        """, String.class)).containsExactly("GAP", "CONFLICT", "INVALID");
                assertThat(jdbc.queryForObject("SELECT last_sequence FROM syndication.recovery_cursor WHERE family_id = ?",
                        Long.class, family)).isEqualTo(3L);
            } finally {
                broker.destroy();
            }
        }
    }

    @Test
    void projectsExactMembersAndWithholdsThroughGapBrokerRestartAndLateRelease() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("23-syndication-recovery-inbox.sql");
            var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
            broker.afterPropertiesSet();
            try {
                var partition = new TopicPartition(TOPIC, 0);
                UUID family = UUID.randomUUID();
                UUID sku = UUID.randomUUID();
                UUID releaseId = UUID.randomUUID();
                UUID hold = UUID.randomUUID();
                Map<String, String> scope = Map.of("market", "VN", "channel", "ONLINE");
                String release = fact(family, 1, "ReleasePublished", Map.of("scope", scope, "releaseId", releaseId,
                        "releaseVersion", 1, "skus", java.util.List.of(Map.of("skuId", sku, "sku", "FIXTURE", "contentRevision", 3))));
                String activeHold = fact(family, 2, "RestrictionChanged", Map.of("scope", scope, "holdId", hold,
                        "holdVersion", 1, "skuId", sku.toString().toUpperCase(java.util.Locale.ROOT), "state", "WITHHELD"));
                String clearance = fact(family, 3, "RestrictionChanged", Map.of("scope", scope, "holdId", hold,
                        "holdVersion", 2, "skuId", sku, "state", "RECHECK_REQUIRED"));
                try (var app = projectionApp(database, broker);
                     var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                    var view = app.getBean(RecoveryChannelProjection.class);
                    assertThat(view.find(family, sku).state()).isEqualTo(State.UNKNOWN);
                    send(app, family, release);
                    await(() -> offset(admin, partition) == 1);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(1, State.RELEASED,
                            new RecoveryChannelProjection.ReleaseMember(releaseId, 1, 1, "FIXTURE", 3)));
                    assertThat(view.find(family, UUID.randomUUID()).state()).isEqualTo(State.NOT_RELEASED);
                    send(app, family, activeHold);
                    await(() -> offset(admin, partition) == 2);
                    assertThat(view.find(family, sku).state()).isEqualTo(State.WITHHELD);
                    assertThat(view.find(family, sku).member()).isNull();
                    send(app, family, clearance);
                    await(() -> offset(admin, partition) == 3);
                    assertThat(view.find(family, sku).state()).isEqualTo(State.RECHECK_REQUIRED);
                    send(app, family, fact(family, 5, "SkuRetired", Map.of("scope", scope, "skuId", sku)));
                    send(app, family, fact(family, 4, "ReleasePublished", Map.of("scope", scope,
                            "releaseId", UUID.randomUUID(), "releaseVersion", 2, "skus",
                            java.util.List.of(Map.of("skuId", sku, "sku", "FIXTURE", "contentRevision", 4)))));
                    await(() -> offset(admin, partition) == 5);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(4, State.RECOVERY_REQUIRED, null));
                }
                var node = broker.getCluster().brokers().values().iterator().next();
                node.shutdown();
                node.awaitShutdown();
                node.startup();
                broker.getCluster().waitForReadyBrokers();
                try (var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()));
                     var app = projectionApp(database, broker)) {
                    assertThat(offset(admin, partition)).isEqualTo(5L);
                    var view = app.getBean(RecoveryChannelProjection.class);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(4, State.RECOVERY_REQUIRED, null));
                    var listener = app.getBean(KafkaListenerEndpointRegistry.class).getListenerContainer("pimRecoveryChannel");
                    var stopped = new java.util.concurrent.CountDownLatch(1);
                    listener.stop(stopped::countDown);
                    assertThat(stopped.await(10, TimeUnit.SECONDS)).isTrue();
                    admin.alterConsumerGroupOffsets(GROUP, Map.of(partition, new OffsetAndMetadata(3)))
                            .all().get(10, TimeUnit.SECONDS);
                    listener.start();
                    await(() -> offset(admin, partition) == 5);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(5, State.RETIRED, null));
                    send(app, family, release);
                    send(app, family, fact(family, 6, "ReleasePublished", Map.of("scope", scope,
                            "releaseId", UUID.randomUUID(), "releaseVersion", 3, "skus",
                            java.util.List.of(Map.of("skuId", sku, "sku", "FIXTURE", "contentRevision", 5)))));
                    await(() -> offset(admin, partition) == 7);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(6, State.RETIRED, null));
                    send(app, family, fact(family, 7, "RestrictionChanged", Map.of("scope", scope, "holdId", hold,
                            "holdVersion", 1, "skuId", sku, "state", "WITHHELD")));
                    await(() -> offset(admin, partition) == 8);
                    assertThat(view.find(family, sku)).isEqualTo(new RecoveryChannelProjection.View(6, State.RECOVERY_REQUIRED, null));
                }
            } finally {
                broker.destroy();
            }
        }
    }

    @Test
    void rebuildsEmptyAndStaleCopiesWithoutMovingKafkaOffsets() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("21-catalog-recovery-outbox.sql");
            database.applyScript("23-syndication-recovery-inbox.sql");
            database.applyScript("24-syndication-recovery-rebuild.sql");
            var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
            broker.afterPropertiesSet();
            UUID family = UUID.randomUUID();
            UUID held = UUID.randomUUID();
            UUID retired = UUID.randomUUID();
            UUID empty = UUID.randomUUID();
            var partition = new TopicPartition(TOPIC, 0);
            try {
                try (var app = rebuildApp(database, broker);
                     var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                    var facts = app.getBean(CatalogRecoveryFacts.class);
                    var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                    var jdbc = app.getBean(JdbcTemplate.class);
                    var view = app.getBean(RecoveryChannelProjection.class);
                    var rebuild = app.getBean(RecoveryProjectionRebuild.class);
                    tx.executeWithoutResult(status -> {
                        facts.release(release(family), List.of(new CatalogRecoveryFacts.Member(held, "HELD", 1),
                                new CatalogRecoveryFacts.Member(retired, "RETIRE", 2)));
                        facts.restriction(family, held, "VN", "ONLINE", UUID.randomUUID(), 1, false);
                        facts.retired(family, retired);
                        facts.release(release(empty), List.of(new CatalogRecoveryFacts.Member(retired, "EMPTY", 1)));
                        facts.retired(empty, retired);
                    });
                    var envelopes = jdbc.queryForList("""
                            SELECT envelope::text FROM catalog.recovery_fact_outbox WHERE family_id = ? ORDER BY sequence
                            """, String.class, family);
                    send(app, family, envelopes.get(0));
                    send(app, family, envelopes.get(1));
                    await(() -> offset(admin, partition) == 2L);
                    assertThat(view.find(family, held).state()).isEqualTo(State.WITHHELD);
                    assertThat(view.find(family, retired).state()).isEqualTo(State.RELEASED);

                    jdbc.execute("""
                            ALTER TABLE syndication.recovery_rebuild ADD CONSTRAINT fixture_reject_cutover CHECK (false)
                            """);
                    assertThatThrownBy(() -> rebuild.rebuild(family, 2))
                            .isInstanceOf(DataIntegrityViolationException.class);
                    assertThat(view.find(family, retired).state()).isEqualTo(State.RELEASED);
                    assertThat(view.find(family, held).cursor()).isEqualTo(2);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Long.class))
                            .isEqualTo(2L);
                    jdbc.execute("ALTER TABLE syndication.recovery_rebuild DROP CONSTRAINT fixture_reject_cutover");

                    assertThat(rebuild.rebuild(family, 2).through()).isEqualTo(3);
                    assertThat(view.find(family, held).state()).isEqualTo(State.WITHHELD);
                    assertThat(view.find(family, retired).state()).isEqualTo(State.RETIRED);
                    assertThat(view.find(empty, retired).state()).isEqualTo(State.UNKNOWN);
                    assertThat(rebuild.rebuild(empty, 0).through()).isEqualTo(2);
                    assertThat(view.find(empty, retired).state()).isEqualTo(State.RETIRED);
                    assertThat(offset(admin, partition)).isEqualTo(2L);

                    send(app, family, envelopes.get(2));
                    await(() -> offset(admin, partition) == 3L);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Long.class))
                            .isEqualTo(5L);
                }
                try (var app = rebuildApp(database, broker)) {
                    var view = app.getBean(RecoveryChannelProjection.class);
                    assertThat(view.find(family, held).state()).isEqualTo(State.WITHHELD);
                    assertThat(view.find(family, retired)).isEqualTo(new RecoveryChannelProjection.View(3, State.RETIRED, null));
                    assertThat(view.find(empty, retired)).isEqualTo(new RecoveryChannelProjection.View(2, State.RETIRED, null));
                }
            } finally {
                broker.destroy();
            }
        }
    }

    static void verifyGovernedJourneyDelivery(PostgresTestDatabase database, UUID family, UUID sku,
                                               UUID replacementRelease) throws Exception {
        database.applyScript("23-syndication-recovery-inbox.sql");
        database.applyScript("24-syndication-recovery-rebuild.sql");
        var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
        broker.afterPropertiesSet();
        var partition = new TopicPartition(TOPIC, 0);
        var target = new RecoverySkuAvailability.Target(family, sku);
        List<UUID> committed;
        String originalRelease;
        try (var analytics = System.getProperty("pim.analytics.script") == null ? null : new AnalyticsConvergenceFixture()) {
            try (var app = journeyDeliveryApp(database, broker);
                 var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var relay = app.getBean(RecoveryFactRelay.class);
                var view = app.getBean(RecoveryChannelProjection.class);
                var availability = ScopedPolicyAssessmentIT.availability(app, Set.of(target));
                assertThat(availability.check(target, "VN", "ONLINE"))
                        .isEqualTo(RecoverySkuAvailability.Eligibility.UNAVAILABLE);
                assertThat(eventIds(jdbc, family, false)).hasSize(4);
                for (int i = 0; i < 4; i++) {
                    assertThat(relay.relayNext()).isTrue();
                }
                await(() -> offset(admin, partition) == 4);
                assertThat(view.find(family, sku).member().releaseId()).isEqualTo(replacementRelease);
                assertThat(availability.check(target, "VN", "ONLINE"))
                        .isEqualTo(RecoverySkuAvailability.Eligibility.ELIGIBLE);

                if (analytics != null) {
                    analytics.capture(Map.of("bootstrap.servers", broker.getBrokersAsString()), partition, 4);
                    analytics.beforeHold(availability, target, replacementRelease);
                    analytics.verifyExternal(availability, target, true);
                    try (var locked = database.dataSource().getConnection()) {
                        locked.setAutoCommit(false);
                        try (var statement = locked.prepareStatement(
                                "SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE")) {
                            statement.setObject(1, family);
                            statement.executeQuery().close();
                            analytics.afterHold(availability, target);
                        } finally {
                            locked.rollback();
                        }
                    }
                }
                app.getBean(ScopedHoldService.class).place(UUID.randomUUID(),
                        new ScopedHold.Scope(family, sku, null, "VN", "ONLINE"), "SAFETY", UUID.randomUUID(),
                        new ScopedHold.Actor("fixture", "steward"));
                assertThat(view.find(family, sku).state()).isEqualTo(State.RELEASED);
                assertThat(availability.check(target, "VN", "ONLINE"))
                        .isEqualTo(RecoverySkuAvailability.Eligibility.UNAVAILABLE);
                if (analytics != null) analytics.afterHold(availability, target);
                assertThat(relay.relayNext()).isTrue();
                await(() -> offset(admin, partition) == 5);
                assertThat(view.find(family, sku).state()).isEqualTo(State.WITHHELD);
                if (analytics != null) analytics.verifyExternal(availability, target, false);
                assertThat(relay.relayNext()).isFalse();
                committed = eventIds(jdbc, family, false);
                assertThat(committed).hasSize(5).doesNotHaveDuplicates().containsExactlyElementsOf(eventIds(jdbc, family, true));
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM catalog.recovery_fact_outbox WHERE family_id = ? AND status = 'ACKNOWLEDGED'
                        """, Long.class, family)).isEqualTo(5);
                originalRelease = jdbc.queryForObject("""
                        SELECT envelope::text FROM catalog.recovery_fact_outbox WHERE family_id = ? AND sequence = 3
                        """, String.class, family);
            }

            var node = broker.getCluster().brokers().values().iterator().next();
            node.shutdown();
            node.awaitShutdown();
            node.startup();
            broker.getCluster().waitForReadyBrokers();
            try (var app = journeyDeliveryApp(database, broker);
                 var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var view = app.getBean(RecoveryChannelProjection.class);
                assertThat(offset(admin, partition)).isEqualTo(5);
                var held = view.find(family, sku);
                assertThat(held.state()).isEqualTo(State.WITHHELD);
                send(app, family, originalRelease);
                await(() -> offset(admin, partition) == 6);

                var rebuild = app.getBean(RecoveryProjectionRebuild.class);
                assertThat(rebuild.rebuild(family, 5).through()).isEqualTo(5);
                assertThat(view.find(family, sku)).isEqualTo(held);
                assertThat(offset(admin, partition)).isEqualTo(6);
                assertThat(eventIds(jdbc, family, true)).containsExactlyElementsOf(committed);
                if (analytics != null) {
                    analytics.capture(Map.of("bootstrap.servers", broker.getBrokersAsString()), partition, 6);
                    var guarded = ScopedPolicyAssessmentIT.availability(app, Set.of(target));
                    analytics.afterHold(guarded, target);
                    analytics.verifyLaterCutoff(guarded, target);
                    analytics.compareLoad(app, guarded, target, Map.of("bootstrap.servers", broker.getBrokersAsString()), partition);
                }
                assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_quarantine", Long.class)).isZero();
                assertThat(ScopedPolicyAssessmentIT.availability(app, Set.of(target)).check(target, "VN", "ONLINE"))
                        .isEqualTo(RecoverySkuAvailability.Eligibility.UNAVAILABLE);
            }
        } finally {
            broker.destroy();
        }
    }

    private static List<UUID> eventIds(JdbcTemplate jdbc, UUID family, boolean inbox) {
        if (inbox) {
            return jdbc.queryForList("""
                    SELECT event_id FROM syndication.recovery_inbox WHERE family_id = ? ORDER BY sequence
                    """, UUID.class, family);
        }
        return jdbc.queryForList("""
                SELECT event_id FROM catalog.recovery_fact_outbox WHERE family_id = ? ORDER BY sequence
                """, UUID.class, family);
    }

    private static org.springframework.context.ConfigurableApplicationContext journeyDeliveryApp(
            PostgresTestDatabase database, EmbeddedKafkaKraftBroker broker) {
        return database.startApplication(context -> TestPropertyValues.of(
                "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                "pim.recovery.fact-outbox=true", "pim.recovery.fact-relay=true",
                "pim.recovery.channel-consumer=true", "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context));
    }

    private static Release release(UUID family) {
        return new Release(UUID.randomUUID(), family, 1, UUID.randomUUID(), 1, "VN", "ONLINE",
                "fixture", "publisher", new ObjectMapper().createObjectNode());
    }

    private static org.springframework.context.ConfigurableApplicationContext rebuildApp(
            PostgresTestDatabase database, EmbeddedKafkaKraftBroker broker) {
        return database.startApplication(context -> TestPropertyValues.of(
                "pim.recovery.fact-outbox=true", "pim.recovery.channel-consumer=true",
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context));
    }

    private static org.springframework.context.ConfigurableApplicationContext projectionApp(
            PostgresTestDatabase database, EmbeddedKafkaKraftBroker broker) {
        return database.startApplication(context -> TestPropertyValues.of(
                "pim.recovery.channel-consumer=true", "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context));
    }

    @SuppressWarnings("unchecked")
    private static void send(org.springframework.context.ApplicationContext app, UUID family, String body) throws Exception {
        ((KafkaTemplate<String, String>) app.getBean(KafkaTemplate.class))
                .send(TOPIC, family.toString(), body).get(10, TimeUnit.SECONDS);
    }

    private static String fact(UUID family, long sequence, String type, Map<String, Object> data) throws Exception {
        return new ObjectMapper().writeValueAsString(Map.of("familyId", family, "eventId", UUID.randomUUID(),
                "sequence", sequence, "type", type, "schemaVersion", 1, "occurredAt", Instant.now().toString(),
                "data", data));
    }

    private static String retirement(UUID family, UUID event, long sequence) throws Exception {
        return new ObjectMapper().writeValueAsString(Map.of("familyId", family, "eventId", event,
                "sequence", sequence, "type", "SkuRetired", "schemaVersion", 1, "occurredAt", Instant.now().toString(),
                "data", Map.of("scope", Map.of("market", "VN", "channel", "ONLINE"), "skuId", UUID.randomUUID())));
    }

    private static long offset(Admin admin, TopicPartition partition) throws Exception {
        var offsets = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
        var value = offsets.get(partition);
        return value == null ? 0 : value.offset();
    }

    private static void await(CheckedCondition condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (condition.matches()) return;
            Thread.sleep(100);
        }
        assertThat(condition.matches()).isTrue();
    }

    private interface CheckedCondition {
        boolean matches() throws Exception;
    }
}
