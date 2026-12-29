package com.retail.pim.bootstrap;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Explicit synthetic lab adapter. A failed batch must be reopened at the committed Kafka checkpoint. */
final class BronzeLabConsumer implements AutoCloseable {
    static final String GROUP = "pim-recovery-bronze-lab-v1";
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final DataSource sink;
    private final KafkaConsumer<byte[], byte[]> consumer;
    private boolean failed;

    BronzeLabConsumer(DataSource sink, Map<String, Object> connection, String topic) {
        this.sink = sink;
        var config = new java.util.HashMap<>(connection);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, GROUP);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        consumer = new KafkaConsumer<>(config, new ByteArrayDeserializer(), new ByteArrayDeserializer());
        consumer.subscribe(List.of(topic));
    }

    int poll(Duration wait) throws SQLException {
        if (failed) {
            throw new IllegalStateException("Reopen Bronze from the committed checkpoint");
        }
        try {
            var records = consumer.poll(wait);
            int count = 0;
            for (var record : records) {
                persist(record);
                consumer.commitSync(Map.of(new TopicPartition(record.topic(), record.partition()),
                        new OffsetAndMetadata(record.offset() + 1)), Duration.ofSeconds(5));
                count++;
            }
            return count;
        } catch (SQLException | RuntimeException failure) {
            failed = true;
            throw failure;
        }
    }

    private void persist(ConsumerRecord<byte[], byte[]> record) throws SQLException {
        var header = header(record);
        try (var connection = sink.getConnection()) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO bronze.receipt
                    (topic, partition_id, broker_offset, source_key, source_value, event_id, family_id,
                     family_sequence, schema_version, fact_type, source_occurred_at, rejection)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (topic, partition_id, broker_offset) DO NOTHING
                    """)) {
                insert.setString(1, record.topic());
                insert.setInt(2, record.partition());
                insert.setLong(3, record.offset());
                insert.setBytes(4, record.key());
                insert.setBytes(5, record.value());
                insert.setObject(6, header.eventId());
                insert.setObject(7, header.familyId());
                insert.setObject(8, header.sequence(), Types.BIGINT);
                insert.setObject(9, header.version(), Types.INTEGER);
                insert.setString(10, header.type());
                insert.setObject(11, header.occurredAt());
                insert.setString(12, header.rejection());
                if (insert.executeUpdate() == 0) {
                    verifyPosition(connection, record);
                }
                connection.commit();
            }
        }
    }

    private static void verifyPosition(java.sql.Connection connection, ConsumerRecord<byte[], byte[]> record)
            throws SQLException {
        try (var query = connection.prepareStatement("""
                SELECT source_key IS NOT DISTINCT FROM ? AND source_value IS NOT DISTINCT FROM ?
                FROM bronze.receipt WHERE topic = ? AND partition_id = ? AND broker_offset = ?
                """)) {
            query.setBytes(1, record.key());
            query.setBytes(2, record.value());
            query.setString(3, record.topic());
            query.setInt(4, record.partition());
            query.setLong(5, record.offset());
            try (var result = query.executeQuery()) {
                if (!result.next() || !result.getBoolean(1)) {
                    throw new SQLException("Bronze source position has different bytes");
                }
            }
        }
    }

    private record Header(UUID eventId, UUID familyId, Long sequence, Integer version, String type,
                          OffsetDateTime occurredAt, String rejection) {
        static Header rejected(String reason) {
            return new Header(null, null, null, null, null, null, reason);
        }
    }

    private static Header header(ConsumerRecord<byte[], byte[]> record) {
        if (record.value() == null || record.key() == null) {
            return Header.rejected("INVALID_ENVELOPE");
        }
        try {
            var root = JSON.readTree(record.value());
            if (root == null || !root.isObject() || !validUuid(root.path("familyId")) || !validUuid(root.path("eventId"))) {
                return Header.rejected("INVALID_ENVELOPE");
            }
            var version = root.path("schemaVersion");
            if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1) {
                return Header.rejected("UNSUPPORTED_SCHEMA");
            }
            var family = UUID.fromString(root.path("familyId").asText());
            var event = UUID.fromString(root.path("eventId").asText());
            var scope = root.path("data").path("scope");
            var type = root.path("type").asText();
            var sequence = root.path("sequence");
            if (!fields(root, Set.of("eventId", "familyId", "occurredAt", "schemaVersion", "sequence", "type", "data", "correlationId"))
                    || (root.has("correlationId") && !validUuid(root.path("correlationId")))
                    || !fields(scope, Set.of("market", "channel"))
                    || !family.toString().equalsIgnoreCase(new String(record.key(), StandardCharsets.UTF_8))
                    || !positive(sequence) || !"VN".equals(scope.path("market").textValue())
                    || !"ONLINE".equals(scope.path("channel").textValue()) || !validData(type, root.path("data"))) {
                return Header.rejected("INVALID_ENVELOPE");
            }
            return new Header(event, family, sequence.longValue(), 1, type,
                    Instant.parse(root.path("occurredAt").asText()).atOffset(ZoneOffset.UTC), null);
        } catch (java.io.IOException | IllegalArgumentException | java.time.DateTimeException failure) {
            return Header.rejected("INVALID_ENVELOPE");
        }
    }

    private static boolean validData(String type, JsonNode data) {
        return switch (type) {
            case "ReleasePublished" -> fields(data, Set.of("scope", "releaseId", "releaseVersion", "skus"))
                    && validUuid(data.path("releaseId")) && positive(data.path("releaseVersion"))
                    && validMembers(data.path("skus"));
            case "RestrictionChanged" -> fields(data, Set.of("scope", "holdId", "holdVersion", "skuId", "state"))
                    && validUuid(data.path("holdId")) && positive(data.path("holdVersion"))
                    && (!data.has("skuId") || validUuid(data.path("skuId")))
                    && Set.of("WITHHELD", "RECHECK_REQUIRED").contains(data.path("state").asText());
            case "SkuRetired" -> fields(data, Set.of("scope", "skuId")) && validUuid(data.path("skuId"));
            default -> false;
        };
    }

    private static boolean validMembers(JsonNode members) {
        if (!members.isArray() || members.isEmpty()) {
            return false;
        }
        var ids = new java.util.HashSet<UUID>();
        for (var member : members) {
            var id = member.path("skuId");
            if (!fields(member, Set.of("skuId", "sku", "contentRevision")) || !validUuid(id) || !ids.add(UUID.fromString(id.asText())) || !member.path("sku").isTextual()
                    || member.path("sku").asText().isBlank() || !positive(member.path("contentRevision"))) {
                return false;
            }
        }
        return true;
    }

    private static boolean fields(JsonNode node, Set<String> allowedFields) {
        return node.isObject() && node.properties().stream().allMatch(field -> allowedFields.contains(field.getKey()));
    }

    private static boolean validUuid(JsonNode value) {
        return value.isTextual() && UUID.fromString(value.asText()).toString().equalsIgnoreCase(value.asText());
    }

    private static boolean positive(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong() && value.longValue() > 0;
    }

    @Override
    public void close() {
        consumer.close(Duration.ofSeconds(5));
    }
}
