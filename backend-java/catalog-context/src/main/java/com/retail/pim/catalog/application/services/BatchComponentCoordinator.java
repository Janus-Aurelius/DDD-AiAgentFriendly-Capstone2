package com.retail.pim.catalog.application.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Isolated reconciliation of the VN/ONLINE restriction and retirement facts already committed by Catalog. */
public final class BatchComponentCoordinator {
    public static final int CHUNK_SIZE = 250;

    public enum State { IDLE, GAP, APPLIED }

    public record Batch(State state, int parents, long sequence) {}

    private record Progress(long completed, UUID lastBundle) {}

    private record Parent(UUID variant, UUID family) {}

    private final NamedParameterJdbcOperations jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public BatchComponentCoordinator(NamedParameterJdbcOperations jdbc, ObjectMapper json,
                                     PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(5);
    }

    public Batch reconcileNext(UUID componentFamily) {
        return transaction.execute(status -> apply(componentFamily));
    }

    private Batch apply(UUID componentFamily) {
        var parameters = new MapSqlParameterSource("componentFamily", componentFamily);
        jdbc.update("""
                INSERT INTO catalog.bundle_reconciliation_progress (component_family_id)
                VALUES (:componentFamily) ON CONFLICT DO NOTHING
                """, parameters);
        var progress = jdbc.queryForObject("""
                SELECT completed_sequence, last_bundle_id FROM catalog.bundle_reconciliation_progress
                WHERE component_family_id = :componentFamily FOR UPDATE
                """, parameters, (row, index) -> new Progress(row.getLong(1), row.getObject(2, UUID.class)));
        long sequence = progress.completed() + 1;
        parameters.addValue("sequence", sequence);
        var facts = jdbc.queryForList("""
                SELECT envelope::text FROM catalog.recovery_fact_outbox
                WHERE family_id = :componentFamily AND sequence = :sequence
                """, parameters, String.class);
        if (facts.isEmpty()) {
            Long head = jdbc.queryForObject("""
                    SELECT COALESCE(MAX(last_sequence), 0) FROM catalog.recovery_fact_counter
                    WHERE family_id = :componentFamily
                    """, parameters, Long.class);
            return new Batch(head >= sequence ? State.GAP : State.IDLE, 0, progress.completed());
        }

        JsonNode fact = parse(facts.get(0));
        JsonNode data = fact.path("data");
        if (fact.path("schemaVersion").asInt(-1) != 1
                || !componentFamily.toString().equals(fact.path("familyId").asText())
                || fact.path("sequence").asLong(-1) != sequence
                || !"VN".equals(data.path("scope").path("market").asText())
                || !"ONLINE".equals(data.path("scope").path("channel").asText())) {
            throw new IllegalStateException("Unsupported bundle reconciliation fact");
        }
        String type = fact.path("type").asText();
        if ("ReleasePublished".equals(type)) {
            advance(parameters, null, true);
            return new Batch(State.APPLIED, 0, sequence);
        }

        UUID component = data.has("skuId") ? UUID.fromString(data.path("skuId").asText()) : null;
        switch (type) {
            case "RestrictionChanged" -> {
                parameters.addValue("kind", "hold").addValue("origin", UUID.fromString(data.path("holdId").asText()));
                String state = data.path("state").asText();
                if (!"WITHHELD".equals(state) && !"RECHECK_REQUIRED".equals(state)) {
                    throw new IllegalStateException("Unsupported restriction state");
                }
                parameters.addValue("withheld", "WITHHELD".equals(state));
            }
            case "SkuRetired" -> parameters.addValue("kind", "retirement")
                    .addValue("origin", java.util.Objects.requireNonNull(component)).addValue("withheld", true);
            default -> throw new IllegalStateException("Unsupported bundle reconciliation fact type");
        }
        parameters.addValue("component", component).addValue("last", progress.lastBundle())
                .addValue("limit", CHUNK_SIZE + 1);
        var parents = jdbc.query("""
                SELECT DISTINCT parent.id, parent.product_family_id
                FROM catalog.bundle_component relation
                JOIN catalog.product_variant component ON component.sku = relation.component_sku
                JOIN catalog.product_variant parent ON parent.id = relation.bundle_variant_id
                WHERE component.product_family_id = :componentFamily
                  AND (CAST(:component AS uuid) IS NULL OR component.id = :component)
                  AND (CAST(:last AS uuid) IS NULL OR parent.id > :last)
                ORDER BY parent.id LIMIT :limit
                """, parameters, (row, index) -> new Parent(row.getObject(1, UUID.class), row.getObject(2, UUID.class)));
        boolean complete = parents.size() <= CHUNK_SIZE;
        var batch = parents.subList(0, Math.min(parents.size(), CHUNK_SIZE));
        if (!batch.isEmpty()) {
            lockAndApply(parameters, batch);
        }
        advance(parameters, complete ? null : batch.get(batch.size() - 1).variant(), complete);
        return new Batch(State.APPLIED, batch.size(), sequence);
    }

    private void lockAndApply(MapSqlParameterSource parameters, List<Parent> parents) {
        parameters.addValue("families", parents.stream().map(Parent::family).distinct().toList())
                .addValue("parents", parents.stream().map(Parent::variant).toList());
        // The database sorts each lock query before locking, and families always precede variants.
        jdbc.queryForList("""
                SELECT id FROM catalog.product_family WHERE id IN (:families) ORDER BY id FOR NO KEY UPDATE
                """, parameters, UUID.class);
        var locked = jdbc.queryForList("""
                SELECT id FROM catalog.product_variant WHERE id IN (:parents) ORDER BY id FOR NO KEY UPDATE
                """, parameters, UUID.class);
        if (locked.isEmpty()) {
            return;
        }
        parameters.addValue("parents", locked);
        if (Boolean.TRUE.equals(parameters.getValue("withheld"))) {
            jdbc.update("""
                    INSERT INTO catalog.bundle_dependency_blocker
                        (bundle_variant_id, component_family_id, origin_kind, origin_id, fact_sequence)
                    SELECT id, :componentFamily, :kind, :origin, :sequence
                    FROM catalog.product_variant WHERE id IN (:parents)
                    ON CONFLICT (bundle_variant_id, component_family_id, origin_kind, origin_id)
                    DO UPDATE SET fact_sequence = EXCLUDED.fact_sequence
                    """, parameters);
        } else {
            jdbc.update("""
                    DELETE FROM catalog.bundle_dependency_blocker
                    WHERE bundle_variant_id IN (:parents) AND component_family_id = :componentFamily
                      AND origin_kind = :kind AND origin_id = :origin
                    """, parameters);
        }
    }

    private void advance(MapSqlParameterSource parameters, UUID last, boolean complete) {
        parameters.addValue("nextLast", last).addValue("complete", complete);
        jdbc.update("""
                UPDATE catalog.bundle_reconciliation_progress
                SET last_bundle_id = :nextLast,
                    completed_sequence = CASE WHEN :complete THEN :sequence ELSE completed_sequence END
                WHERE component_family_id = :componentFamily
                """, parameters);
    }

    private JsonNode parse(String envelope) {
        try {
            return json.readTree(envelope);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Invalid committed Catalog fact", failure);
        }
    }
}
