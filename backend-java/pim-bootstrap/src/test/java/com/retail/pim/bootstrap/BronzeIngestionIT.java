package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay;
import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BronzeIngestionIT {
    private static final String TOPIC = RecoveryChannelInbox.TOPIC;
    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);

    @Test
    void independentSinkReconcilesAfterOutageReplayAndLateFacts() throws Exception {
        try (var source = PostgresTestDatabase.create()) {
            String role = "bronze_" + UUID.randomUUID().toString().replace("-", "");
            String password = UUID.randomUUID().toString();
            var owner = new JdbcTemplate(source.maintenance());
            owner.execute("CREATE ROLE " + role + " LOGIN PASSWORD '" + password + "'");
            try (var bronze = PostgresTestDatabase.create()) {
                source.installSchema();
                source.applyScript("21-catalog-recovery-outbox.sql");
                source.applyScript("22-catalog-recovery-relay.sql");
                source.applyScript("23-syndication-recovery-inbox.sql");
                owner.execute("REVOKE CONNECT ON DATABASE " + source.name() + " FROM PUBLIC");
                bronze.execute(new ClassPathResource("bronze/receipts.sql").getContentAsString(StandardCharsets.UTF_8));
                bronze.execute("GRANT USAGE ON SCHEMA bronze TO " + role);
                bronze.execute("GRANT SELECT, INSERT ON bronze.receipt TO " + role);
                var writer = new PGSimpleDataSource();
                writer.setURL(bronze.dataSource().getURL());
                writer.setUser(role);
                writer.setPassword(password);
                var forbidden = new PGSimpleDataSource();
                forbidden.setURL(source.dataSource().getURL());
                forbidden.setUser(role);
                forbidden.setPassword(password);
                assertThatThrownBy(forbidden::getConnection).isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> new JdbcTemplate(writer).update("DELETE FROM bronze.receipt"))
                        .isInstanceOf(org.springframework.dao.DataAccessException.class);
                verifyFlow(source, bronze, writer);
            } finally {
                owner.execute("DROP ROLE " + role);
            }
        }
    }

    private static void verifyFlow(PostgresTestDatabase source, PostgresTestDatabase bronze, PGSimpleDataSource writer)
            throws Exception {
        var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
        broker.afterPropertiesSet();
        UUID family = UUID.randomUUID();
        var sink = new JdbcTemplate(bronze.dataSource());
        List<UUID> sourceIds;
        List<String> envelopes;
        try {
            try (var app = deliveryApp(source, broker);
                 var admin = Admin.create(connection(broker))) {
                UUID sku = UUID.randomUUID();
                UUID secondSku = UUID.randomUUID();
                var outbox = app.getBean(CatalogRecoveryFacts.class);
                new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
                    var release = new Release(UUID.randomUUID(), family, 1, UUID.randomUUID(), 1, "VN", "ONLINE",
                            "fixture", "publisher", new ObjectMapper().createObjectNode());
                    var members = new java.util.ArrayList<CatalogRecoveryFacts.Member>();
                    members.add(new CatalogRecoveryFacts.Member(sku, "BRONZE", 1));
                    if (System.getProperty("pim.analytics.gold") != null) {
                        members.add(new CatalogRecoveryFacts.Member(secondSku, "BRONZE-2", 1));
                    }
                    outbox.release(release, members);
                    outbox.restriction(family, sku, "VN", "ONLINE", UUID.randomUUID(), 1, false);
                    outbox.retired(family, sku);
                });
                var jdbc = app.getBean(JdbcTemplate.class);
                sourceIds = jdbc.queryForList("""
                        SELECT event_id FROM catalog.recovery_fact_outbox WHERE family_id = ? ORDER BY sequence
                        """, UUID.class, family);
                envelopes = jdbc.queryForList("""
                        SELECT envelope::text FROM catalog.recovery_fact_outbox WHERE family_id = ? ORDER BY sequence
                        """, String.class, family);
                assertThat(sourceIds).hasSize(3);
                var relay = app.getBean(RecoveryFactRelay.class);
                assertThat(relay.relayNext()).isTrue();
                try (var consumer = new BronzeLabConsumer(writer, connection(broker), TOPIC)) {
                    pollTo(consumer, admin, 1);
                }
                if (System.getProperty("pim.analytics.gold") != null) {
                    GoldForecastFixture.verify(sink, family, List.of(sku, secondSku), () -> {
                        app.close();
                        var kafka = broker.getCluster().brokers().values().iterator().next();
                        kafka.shutdown();
                        kafka.awaitShutdown();
                        kafka.startup();
                        broker.getCluster().waitForReadyBrokers();
                        String bootstrap = broker.getCluster().bootstrapServers();
                        Map<String, Object> freshConnection = Map.of("bootstrap.servers", bootstrap);
                        try (var restartedApp = deliveryApp(source, bootstrap);
                             var restartedAdmin = Admin.create(freshConnection);
                             var restarted = new BronzeLabConsumer(writer, freshConnection, TOPIC)) {
                            assertThat(offset(restartedAdmin, BronzeLabConsumer.GROUP)).isEqualTo(1);
                            publish(restartedApp, family, envelopes.get(0));
                            pollTo(restarted, restartedAdmin, 2);
                        }
                    });
                    return;
                }

                // Bronze stays offline while PIM transports and projects both subsequent facts.
                assertThat(relay.relayNext()).isTrue();
                assertThat(relay.relayNext()).isTrue();
                awaitOffset(admin, RecoveryChannelInbox.GROUP, 3);
                assertThat(jdbc.queryForList("""
                        SELECT event_id FROM syndication.recovery_inbox WHERE family_id = ? ORDER BY sequence
                        """, UUID.class, family)).containsExactlyElementsOf(sourceIds);
                assertThat(offset(admin, BronzeLabConsumer.GROUP)).isEqualTo(1);
                assertThat(sink.queryForObject("SELECT count(*) FROM bronze.receipt", Long.class)).isEqualTo(1);
            }

            var kafka = broker.getCluster().brokers().values().iterator().next();
            kafka.shutdown();
            kafka.awaitShutdown();
            kafka.startup();
            broker.getCluster().waitForReadyBrokers();
            try (var admin = Admin.create(connection(broker)); var app = deliveryApp(source, broker)) {
                // Force a durable write failure before offset commit. Reopen from the prior checkpoint.
                bronze.execute("ALTER TABLE bronze.receipt ADD CONSTRAINT fixture_bronze_outage CHECK (broker_offset = 0)");
                try (var consumer = new BronzeLabConsumer(writer, connection(broker), TOPIC)) {
                    assertThatThrownBy(() -> pollTo(consumer, admin, 3)).isInstanceOf(SQLException.class);
                    assertThat(offset(admin, BronzeLabConsumer.GROUP)).isEqualTo(1);
                } finally {
                    bronze.execute("ALTER TABLE bronze.receipt DROP CONSTRAINT fixture_bronze_outage");
                }
                try (var consumer = new BronzeLabConsumer(writer, connection(broker), TOPIC)) {
                    pollTo(consumer, admin, 3);
                }
                assertThat(sink.queryForList("""
                        SELECT event_id FROM bronze.receipt ORDER BY broker_offset
                        """, UUID.class)).containsExactlyElementsOf(sourceIds);

                admin.alterConsumerGroupOffsets(BronzeLabConsumer.GROUP, Map.of(PARTITION, new OffsetAndMetadata(0)))
                        .all().get(5, TimeUnit.SECONDS);
                try (var consumer = new BronzeLabConsumer(writer, connection(broker), TOPIC)) {
                    pollTo(consumer, admin, 3);
                    assertThat(sink.queryForObject("SELECT count(*) FROM bronze.receipt", Long.class)).isEqualTo(3);
                    assertThat(offset(admin, RecoveryChannelInbox.GROUP)).isEqualTo(3);

                    // The same exact bytes at a new broker position create a delivery receipt only.
                    publish(app, family, envelopes.get(0));
                    pollTo(consumer, admin, 4);
                    assertThat(sink.queryForObject("SELECT fact_count FROM bronze.family_watermark", Long.class))
                            .isEqualTo(3);
                    assertThat(sink.queryForObject("SELECT contiguous FROM bronze.family_watermark", Boolean.class))
                            .isTrue();
                    var json = new ObjectMapper();
                    var payload = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(envelopes.get(0));
                    payload.put("eventId", UUID.randomUUID().toString()).put("sequence", 5);
                    publish(app, family, payload.toString());
                    pollTo(consumer, admin, 5);
                    assertThat(sink.queryForObject("SELECT contiguous FROM bronze.family_watermark", Boolean.class))
                            .isFalse();
                    payload.put("eventId", UUID.randomUUID().toString()).put("sequence", 4);
                    publish(app, family, payload.toString());
                    pollTo(consumer, admin, 6);
                    assertThat(sink.queryForObject("SELECT contiguous FROM bronze.family_watermark", Boolean.class))
                            .isTrue();
                    payload.put("schemaVersion", 2);
                    publish(app, family, payload.toString());
                    pollTo(consumer, admin, 7);
                    assertThat(sink.queryForObject("SELECT rejection FROM bronze.receipt WHERE broker_offset = 6",
                            String.class)).isEqualTo("UNSUPPORTED_SCHEMA");
                    assertThat(sink.queryForObject("SELECT fact_count FROM bronze.family_watermark", Long.class))
                            .isEqualTo(5);
                    payload.put("schemaVersion", 1).put("unexpected", true);
                    publish(app, family, payload.toString());
                    pollTo(consumer, admin, 8);
                    assertThat(sink.queryForObject("SELECT rejection FROM bronze.receipt WHERE broker_offset = 7",
                            String.class)).isEqualTo("INVALID_ENVELOPE");
                    publish(app, family, "");
                    pollTo(consumer, admin, 9);
                    assertThat(sink.queryForObject("SELECT rejection FROM bronze.receipt WHERE broker_offset = 8",
                            String.class)).isEqualTo("INVALID_ENVELOPE");
                    assertThat(sink.queryForObject("SELECT rejected_count FROM bronze.partition_watermark",
                            Long.class)).isEqualTo(3);
                }
            }
        } finally {
            broker.destroy();
        }
    }

    private static org.springframework.context.ConfigurableApplicationContext deliveryApp(
            PostgresTestDatabase source, EmbeddedKafkaKraftBroker broker) {
        return deliveryApp(source, broker.getBrokersAsString());
    }

    private static org.springframework.context.ConfigurableApplicationContext deliveryApp(
            PostgresTestDatabase source, String bootstrap) {
        return source.startApplication(context -> TestPropertyValues.of(
                "pim.recovery.fact-outbox=true", "pim.recovery.fact-relay=true", "pim.recovery.channel-consumer=true",
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.bootstrap-servers=" + bootstrap).applyTo(context));
    }

    private static Map<String, Object> connection(EmbeddedKafkaKraftBroker broker) {
        return Map.of("bootstrap.servers", broker.getBrokersAsString());
    }

    private static long offset(Admin admin, String group) throws Exception {
        var positions = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
        var position = positions.get(PARTITION);
        return position == null ? 0 : position.offset();
    }

    private static void pollTo(BronzeLabConsumer consumer, Admin admin, long expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (offset(admin, BronzeLabConsumer.GROUP) < expected && System.nanoTime() < deadline) {
            consumer.poll(Duration.ofMillis(300));
        }
        assertThat(offset(admin, BronzeLabConsumer.GROUP)).isEqualTo(expected);
    }

    private static void awaitOffset(Admin admin, String group, long expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (offset(admin, group) < expected && System.nanoTime() < deadline) {
            Thread.sleep(100);
        }
        assertThat(offset(admin, group)).isEqualTo(expected);
    }

    @SuppressWarnings("unchecked")
    private static void publish(org.springframework.context.ApplicationContext app, UUID family, String envelope)
            throws Exception {
        ((KafkaTemplate<String, String>) app.getBean(KafkaTemplate.class)).send(TOPIC, family.toString(), envelope)
                .get(5, TimeUnit.SECONDS);
    }
}
