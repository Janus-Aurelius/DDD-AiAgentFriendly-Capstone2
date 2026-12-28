package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

class RecoveryFactRelayIT {
    private static final String TOPIC = "catalog.recovery.facts.v1";

    @Test
    void retainsOrderAndOriginalIdentityThroughAcknowledgementFailuresAndRedrive() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("21-catalog-recovery-outbox.sql");
            database.applyScript("22-catalog-recovery-relay.sql");
            var broker = new EmbeddedKafkaKraftBroker(1, 1, TOPIC);
            broker.brokerProperty("message.max.bytes", "2048");
            broker.afterPropertiesSet();
            try (var app = database.startApplication(context -> TestPropertyValues.of(
                    "pim.recovery.fact-outbox=true", "pim.recovery.fact-relay=true",
                    "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context))) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var manager = app.getBean(PlatformTransactionManager.class);
                var relay = app.getBean(RecoveryFactRelay.class);
                var outbox = app.getBean(CatalogRecoveryFacts.class);
                var tx = new TransactionTemplate(manager);
                var family = UUID.randomUUID();
                var sku = UUID.randomUUID();
                tx.executeWithoutResult(status -> {
                    outbox.retired(family, sku);
                    outbox.restriction(family, sku, "VN", "ONLINE", UUID.randomUUID(), 1, false);
                });
                var ids = jdbc.queryForList("""
                        SELECT event_id FROM catalog.recovery_fact_outbox WHERE family_id = ? ORDER BY sequence
                        """, UUID.class, family);

                var factory = producer(broker.getBrokersAsString());
                try {
                    var real = new KafkaTemplate<>(factory);
                    var delayed = spy(real);
                    var sent = new CountDownLatch(1);
                    var permitAck = new CompletableFuture<Void>();
                    doAnswer(invocation -> {
                        var result = real.send(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
                        sent.countDown();
                        return result.thenCombine(permitAck, (ack, gate) -> ack);
                    }).when(delayed).send(anyString(), anyString(), anyString());
                    var secondWorker = new RecoveryFactRelay(jdbc, delayed, manager);
                    var worker = Executors.newSingleThreadExecutor();
                    try {
                        var pending = worker.submit(secondWorker::relayNext);
                        assertThat(sent.await(5, TimeUnit.SECONDS)).isTrue();
                        assertThat(status(jdbc, ids.get(0))).isEqualTo("PENDING");
                        assertThat(relay.relayNext()).isFalse();
                        permitAck.complete(null);
                        assertThat(pending.get(8, TimeUnit.SECONDS)).isTrue();
                    } finally {
                        permitAck.complete(null);
                        worker.shutdownNow();
                    }
                } finally {
                    factory.destroy();
                }
                assertThat(status(jdbc, ids.get(0))).isEqualTo("ACKNOWLEDGED");

                jdbc.execute("""
                        ALTER TABLE catalog.recovery_fact_outbox
                        ADD CONSTRAINT fixture_completion_failure
                        CHECK (sequence <> 2 OR status <> 'ACKNOWLEDGED')
                        """);
                assertThatThrownBy(relay::relayNext).isInstanceOf(DataIntegrityViolationException.class);
                assertThat(status(jdbc, ids.get(1))).isEqualTo("PENDING");
                jdbc.execute("ALTER TABLE catalog.recovery_fact_outbox DROP CONSTRAINT fixture_completion_failure");
                assertThat(relay.relayNext()).isTrue();
                assertThat(status(jdbc, ids.get(1))).isEqualTo("ACKNOWLEDGED");
                assertThat(jdbc.queryForObject("""
                        SELECT broker_offset FROM catalog.recovery_fact_outbox WHERE event_id = ?
                        """, Long.class, ids.get(1))).isEqualTo(2L);

                var large = UUID.randomUUID();
                var release = new Release(UUID.randomUUID(), large, 1, UUID.randomUUID(), 1, "VN", "ONLINE",
                        "fixture", "publisher", new ObjectMapper().createObjectNode());
                tx.executeWithoutResult(status -> {
                    outbox.release(release, List.of(new CatalogRecoveryFacts.Member(sku, "X".repeat(8192), 1)));
                    outbox.retired(large, sku);
                });
                var failedId = jdbc.queryForObject("""
                        SELECT event_id FROM catalog.recovery_fact_outbox WHERE family_id = ? AND sequence = 1
                        """, UUID.class, large);

                try (var unavailable = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                    var disconnected = producer("127.0.0.1:" + unavailable.getLocalPort());
                    try {
                        var offline = new RecoveryFactRelay(jdbc, new KafkaTemplate<>(disconnected), manager);
                        assertThat(offline.relayNext()).isTrue();
                        assertThat(status(jdbc, failedId)).isEqualTo("PENDING");
                        assertThat(jdbc.queryForObject(
                                "SELECT attempts FROM catalog.recovery_fact_outbox WHERE event_id = ?", Integer.class, failedId))
                                .isEqualTo(1);
                    } finally {
                        disconnected.destroy();
                    }
                }

                var config = new ConfigResource(ConfigResource.Type.TOPIC, TOPIC);
                try (var admin = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                    for (int retry = 0; retry < 4; retry++) {
                        jdbc.update("UPDATE catalog.recovery_fact_outbox SET retry_at = clock_timestamp() WHERE event_id = ?", failedId);
                        assertThat(relay.relayNext()).isTrue();
                    }
                    assertThat(jdbc.queryForMap("""
                            SELECT status, attempts, last_failure FROM catalog.recovery_fact_outbox WHERE event_id = ?
                            """, failedId)).containsEntry("status", "FAILED").containsEntry("attempts", 5)
                            .containsEntry("last_failure", "ACK_FAILED");
                    assertThat(relay.relayNext()).isFalse();
                    setMaxBytes(admin, config, "1048576");
                    assertThat(relay.redrive(failedId, "Fixture broker limit restored")).isTrue();
                    assertThat(relay.redrive(failedId, "Duplicate redrive")).isFalse();
                    for (int retry = 0; retry < 4 && "PENDING".equals(status(jdbc, failedId)); retry++) {
                        jdbc.update("UPDATE catalog.recovery_fact_outbox SET retry_at = clock_timestamp() WHERE event_id = ?", failedId);
                        assertThat(relay.relayNext()).isTrue();
                        if ("PENDING".equals(status(jdbc, failedId))) {
                            Thread.sleep(250);
                        }
                    }
                    assertThat(status(jdbc, failedId)).isEqualTo("ACKNOWLEDGED");
                    assertThat(relay.relayNext()).isTrue();
                    assertThat(relay.relayNext()).isFalse();
                }

                assertThat(status(jdbc, failedId)).isEqualTo("ACKNOWLEDGED");
                var remaining = jdbc.queryForObject("""
                        SELECT event_id FROM catalog.recovery_fact_outbox WHERE family_id = ? AND sequence = 2
                        """, UUID.class, large);
                assertThat(brokerFacts(broker.getBrokersAsString())).containsExactly(
                        family + "/" + ids.get(0), family + "/" + ids.get(1), family + "/" + ids.get(1),
                        large + "/" + failedId, large + "/" + remaining);
            } finally {
                broker.destroy();
            }
        }
    }

    private static DefaultKafkaProducerFactory<String, String> producer(String address) {
        return new DefaultKafkaProducerFactory<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, address,
                ProducerConfig.ACKS_CONFIG, "all", ProducerConfig.MAX_BLOCK_MS_CONFIG, 1500,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 2000, ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 5000),
                new StringSerializer(), new StringSerializer());
    }

    private static String status(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject("SELECT status FROM catalog.recovery_fact_outbox WHERE event_id = ?", String.class, id);
    }

    private static void setMaxBytes(Admin admin, ConfigResource config, String max) throws Exception {
        admin.incrementalAlterConfigs(Map.of(config, List.of(new AlterConfigOp(
                new ConfigEntry("max.message.bytes", max), AlterConfigOp.OpType.SET)))).all().get(10, TimeUnit.SECONDS);
    }

    private static List<String> brokerFacts(String address) throws Exception {
        var json = new ObjectMapper();
        try (var consumer = new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, address,
                ConsumerConfig.GROUP_ID_CONFIG, "relay-proof", ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false),
                new StringDeserializer(), new StringDeserializer())) {
            var partition = new TopicPartition(TOPIC, 0);
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            var facts = new ArrayList<String>();
            long end = consumer.endOffsets(List.of(partition), Duration.ofSeconds(5)).get(partition);
            long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
            while (consumer.position(partition) < end && System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(300))) {
                    facts.add(record.key() + "/" + json.readTree(record.value()).path("eventId").asText());
                }
            }
            assertThat(consumer.position(partition)).isEqualTo(end);
            return facts;
        }
    }
}
