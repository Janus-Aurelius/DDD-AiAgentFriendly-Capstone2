package com.retail.pim.syndication.infrastructure.database;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RecoveryChannelInbox {
    public static final String TOPIC = "catalog.recovery.facts.v1";
    public static final String GROUP = "pim-recovery-channel-v1";

    public enum Result { APPLIED, REPLAY, QUARANTINED }

    record Fact(UUID id, UUID family, long sequence, String effectKey, JsonNode data) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    public RecoveryChannelInbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Result accept(ConsumerRecord<String, String> record) {
        if (!TOPIC.equals(record.topic())) {
            throw new IllegalArgumentException("Unexpected recovery topic");
        }
        Fact fact;
        try {
            fact = parse(record.key(), record.value());
        } catch (IllegalArgumentException | JsonProcessingException | DateTimeParseException invalid) {
            return quarantine(record, optionalUuid(record.key()), "INVALID");
        }
        jdbc.update("INSERT INTO syndication.recovery_cursor (family_id) VALUES (?) ON CONFLICT DO NOTHING", fact.family());
        long cursor = jdbc.queryForObject("""
                SELECT last_sequence FROM syndication.recovery_cursor WHERE family_id = ? FOR UPDATE
                """, Long.class, fact.family());
        var prior = jdbc.queryForList("""
                SELECT family_id = ? AND sequence = ? AND envelope = ?::jsonb
                FROM syndication.recovery_inbox WHERE event_id = ? OR (family_id = ? AND sequence = ?)
                """, Boolean.class, fact.family(), fact.sequence(), record.value(), fact.id(), fact.family(), fact.sequence());
        if (!prior.isEmpty()) {
            if (prior.size() == 1 && prior.get(0)) {
                resolveGap(record);
                return Result.REPLAY;
            }
            return quarantine(record, fact.family(), "CONFLICT");
        }
        if (fact.sequence() <= cursor) {
            return quarantine(record, fact.family(), "CONFLICT");
        }
        if (fact.sequence() - cursor != 1) {
            return quarantine(record, fact.family(), "GAP");
        }
        if (!advancesEffect(fact)) {
            return quarantine(record, fact.family(), "CONFLICT");
        }
        int inserted = jdbc.update("""
                INSERT INTO syndication.recovery_inbox (event_id, family_id, sequence, envelope)
                VALUES (?, ?, ?, ?::jsonb) ON CONFLICT DO NOTHING
                """, fact.id(), fact.family(), fact.sequence(), record.value());
        if (inserted == 0) {
            return quarantine(record, fact.family(), "CONFLICT");
        }
        jdbc.update("""
                INSERT INTO syndication.recovery_effect (family_id, effect_key, envelope) VALUES (?, ?, ?::jsonb)
                ON CONFLICT (family_id, effect_key) DO UPDATE SET envelope = EXCLUDED.envelope
                """, fact.family(), fact.effectKey(), record.value());
        jdbc.update("UPDATE syndication.recovery_cursor SET last_sequence = ? WHERE family_id = ?",
                fact.sequence(), fact.family());
        resolveGap(record);
        return Result.APPLIED;
    }

    @Transactional(readOnly = true)
    public boolean requiresRecovery(UUID familyId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM syndication.recovery_quarantine
                               WHERE resolved_at IS NULL AND (family_id IS NULL OR family_id = ?))
                """, Boolean.class, familyId));
    }

    private boolean advancesEffect(Fact fact) {
        if (fact.effectKey().startsWith("retirement/")) {
            return true;
        }
        String version = versionField(fact);
        var prior = jdbc.query("""
                SELECT (e.envelope->'data'->>?)::bigint AS prior_version,
                       (e.envelope->'data'->>'skuId')::uuid AS prior_sku
                FROM syndication.recovery_effect e WHERE e.family_id = ? AND e.effect_key = ?
                """, (row, index) -> isNewer(fact, row.getLong(1), row.getObject(2, UUID.class)),
                version, fact.family(), fact.effectKey());
        return prior.isEmpty() || prior.get(0);
    }

    static boolean isNewer(Fact current, Fact previous) {
        if (current.effectKey().startsWith("retirement/")) {
            return true;
        }
        return isNewer(current, previous.data().path(versionField(current)).longValue(),
                optionalUuid(previous.data().path("skuId").textValue()));
    }

    private static boolean isNewer(Fact current, long previousVersion, UUID previousSku) {
        return current.data().path(versionField(current)).longValue() > previousVersion
                && java.util.Objects.equals(optionalUuid(current.data().path("skuId").textValue()), previousSku);
    }

    private static String versionField(Fact fact) {
        return fact.effectKey().equals("release") ? "releaseVersion" : "holdVersion";
    }

    private void resolveGap(ConsumerRecord<String, String> record) {
        jdbc.update("""
                UPDATE syndication.recovery_quarantine SET resolved_at = clock_timestamp()
                WHERE partition_id = ? AND broker_offset = ? AND record_key = ? AND envelope = ?
                  AND reason = 'GAP' AND resolved_at IS NULL
                """, record.partition(), record.offset(), bytes(record.key()), bytes(record.value()));
    }

    private Result quarantine(ConsumerRecord<String, String> record, UUID family, String reason) {
        jdbc.update("""
                INSERT INTO syndication.recovery_quarantine
                    (partition_id, broker_offset, family_id, reason, record_key, envelope)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, record.partition(), record.offset(), family, reason, bytes(record.key()), bytes(record.value()));
        return Result.QUARANTINED;
    }

    Fact parse(String key, String value) throws JsonProcessingException {
        require(value != null);
        JsonNode root = json.readTree(value);
        require(root != null && root.isObject());
        exactFields(root, Set.of("eventId", "familyId", "occurredAt", "schemaVersion", "sequence", "type", "data", "correlationId"));
        UUID family = uuid(root.path("familyId"));
        require(family.equals(optionalUuid(key)));
        UUID id = uuid(root.path("eventId"));
        require(positive(root.path("schemaVersion")) == 1);
        long sequence = positive(root.path("sequence"));
        require(root.path("occurredAt").isTextual());
        Instant.parse(root.path("occurredAt").textValue());
        if (root.has("correlationId")) {
            uuid(root.path("correlationId"));
        }
        var data = root.path("data");
        require(data.isObject());
        var scope = data.path("scope");
        require(scope.isObject() && scope.size() == 2
                && "VN".equals(scope.path("market").textValue()) && "ONLINE".equals(scope.path("channel").textValue()));
        String effect = switch (root.path("type").asText()) {
            case "ReleasePublished" -> {
                exactFields(data, Set.of("scope", "releaseId", "releaseVersion", "skus"));
                uuid(data.path("releaseId"));
                positive(data.path("releaseVersion"));
                var members = data.path("skus");
                require(members.isArray() && !members.isEmpty());
                var ids = new HashSet<UUID>();
                for (var member : members) {
                    require(member.isObject());
                    exactFields(member, Set.of("skuId", "sku", "contentRevision"));
                    require(ids.add(uuid(member.path("skuId"))));
                    require(member.path("sku").isTextual() && !member.path("sku").textValue().isBlank()
                            && member.path("sku").textValue().indexOf(0) < 0);
                    positive(member.path("contentRevision"));
                }
                yield "release";
            }
            case "RestrictionChanged" -> {
                exactFields(data, Set.of("scope", "holdId", "holdVersion", "skuId", "state"));
                if (data.has("skuId")) uuid(data.path("skuId"));
                positive(data.path("holdVersion"));
                require(Set.of("WITHHELD", "RECHECK_REQUIRED").contains(data.path("state").asText()));
                yield "hold/" + uuid(data.path("holdId"));
            }
            case "SkuRetired" -> {
                exactFields(data, Set.of("scope", "skuId"));
                yield "retirement/" + uuid(data.path("skuId"));
            }
            default -> throw new IllegalArgumentException("Unsupported recovery fact");
        };
        return new Fact(id, family, sequence, effect, data);
    }

    private static void exactFields(JsonNode object, Set<String> allowed) {
        require(object.properties().stream().allMatch(entry -> allowed.contains(entry.getKey())));
    }

    private static long positive(JsonNode node) {
        require(node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0);
        return node.longValue();
    }

    private static UUID uuid(JsonNode node) {
        UUID value = optionalUuid(node.textValue());
        require(value != null);
        return value;
    }

    private static UUID optionalUuid(String text) {
        if (text == null) return null;
        try {
            UUID id = UUID.fromString(text);
            return id.toString().equalsIgnoreCase(text) ? id : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static byte[] bytes(String value) {
        return value == null ? null : value.getBytes(StandardCharsets.UTF_8);
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid recovery fact");
    }
}
