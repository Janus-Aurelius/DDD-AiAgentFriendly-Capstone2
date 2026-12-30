package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PostgresCatalogRecoveryFacts implements CatalogRecoveryFacts {
    private static final String MARKET = "VN";
    private static final String CHANNEL = "ONLINE";
    private static final String TOPIC = "catalog.recovery.facts.v1";
    private static final Map<String, String> SCOPE = Map.of("market", MARKET, "channel", CHANNEL);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final boolean enabled;

    public PostgresCatalogRecoveryFacts(JdbcTemplate jdbc, ObjectMapper json,
                                       @Value("${pim.recovery.fact-outbox:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.json = json;
        this.enabled = enabled;
    }

    @Override
    public void release(Release release, List<Member> members) {
        if (enabled && MARKET.equals(release.market()) && CHANNEL.equals(release.channel())) {
            append(release.familyId(), "ReleasePublished", Map.of(
                    "scope", SCOPE, "releaseId", release.id(), "releaseVersion", release.version(), "skus", members));
        }
    }

    @Override
    public void restriction(UUID familyId, UUID skuId, String market, String channel, UUID holdId,
                            long holdVersion, boolean cleared) {
        if (enabled && (market == null || MARKET.equals(market)) && (channel == null || CHANNEL.equals(channel))) {
            Map<String, Object> data = new HashMap<>();
            data.put("scope", SCOPE);
            data.put("holdId", holdId);
            data.put("holdVersion", holdVersion);
            data.put("state", cleared ? "RECHECK_REQUIRED" : "WITHHELD");
            if (skuId != null) {
                data.put("skuId", skuId);
            }
            append(familyId, "RestrictionChanged", data);
        }
    }

    @Override
    public void retired(UUID familyId, UUID skuId) {
        if (enabled) {
            append(familyId, "SkuRetired", Map.of("scope", SCOPE, "skuId", skuId));
        }
    }

    private void append(UUID familyId, String type, Map<String, Object> data) {
        long sequence = jdbc.queryForObject("""
                INSERT INTO catalog.recovery_fact_counter (family_id, last_sequence) VALUES (?, 1)
                ON CONFLICT (family_id) DO UPDATE
                SET last_sequence = catalog.recovery_fact_counter.last_sequence + 1
                RETURNING last_sequence
                """, Long.class, familyId);
        UUID eventId = UUID.randomUUID();
        var envelope = json.valueToTree(Map.of("eventId", eventId, "type", type, "schemaVersion", 1,
                "occurredAt", Instant.now().toString(), "familyId", familyId, "sequence", sequence, "data", data));
        jdbc.update("""
                INSERT INTO catalog.recovery_fact_outbox (event_id, family_id, sequence, topic, envelope)
                VALUES (?, ?, ?, ?, ?::jsonb)
                """, eventId, familyId, sequence, TOPIC, envelope.toString());
    }
}
