package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Eligibility;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.shared.exceptions.DomainException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal opt-in synthetic consumer. The approved composition is trusted lab configuration. */
public final class RecoveryBundleEligibility {
    public record Dependency(UUID relationId, Target component, String sku, int quantity) {}

    private final RecoverySkuAvailability skuEligibility;
    private final NamedParameterJdbcOperations jdbc;
    private final TransactionTemplate transaction;
    private final Map<Target, Set<Dependency>> verifiedCompositions;

    public RecoveryBundleEligibility(RecoverySkuAvailability skuEligibility, NamedParameterJdbcOperations jdbc,
                                     PlatformTransactionManager manager, Map<Target, Set<Dependency>> compositions) {
        this.skuEligibility = skuEligibility;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setTimeout(2);
        var verified = new java.util.HashMap<Target, Set<Dependency>>();
        compositions.forEach((target, dependencies) -> verified.put(target, Set.copyOf(dependencies)));
        this.verifiedCompositions = Map.copyOf(verified);
    }

    public Eligibility check(Target bundle, String market, String channel) {
        if (bundle == null || !"VN".equals(market) || !"ONLINE".equals(channel)) {
            return Eligibility.UNAVAILABLE;
        }
        var expected = verifiedCompositions.get(bundle);
        if (expected == null || expected.isEmpty()) {
            return Eligibility.UNAVAILABLE;
        }
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> eligible(bundle, expected, market, channel)))
                    ? Eligibility.ELIGIBLE : Eligibility.UNAVAILABLE;
        } catch (DataAccessException | TransactionException | DomainException | IllegalArgumentException unavailable) {
            return Eligibility.UNAVAILABLE;
        }
    }

    private boolean eligible(Target bundle, Set<Dependency> expected, String market, String channel) {
        var dependencies = jdbc.query("""
                SELECT relation.id, component.product_family_id, component.id AS sku_id,
                       relation.component_sku, relation.required_qty
                FROM catalog.bundle_component relation
                LEFT JOIN catalog.product_variant component ON component.sku = relation.component_sku
                WHERE relation.bundle_variant_id = :bundle
                """, Map.of("bundle", bundle.skuId()), (row, index) -> new Dependency(
                row.getObject("id", UUID.class),
                new Target(row.getObject("product_family_id", UUID.class), row.getObject("sku_id", UUID.class)),
                row.getString("component_sku"), row.getInt("required_qty")));
        if (!Set.copyOf(dependencies).equals(expected)) {
            return false;
        }
        var families = new java.util.HashSet<UUID>();
        families.add(bundle.familyId());
        for (var dependency : dependencies) {
            if (dependency.component().familyId() == null || dependency.component().skuId() == null
                    || dependency.component().equals(bundle)) {
                return false;
            }
            families.add(dependency.component().familyId());
        }
        if (jdbc.queryForList("""
                SELECT id FROM catalog.product_family WHERE id IN (:families) ORDER BY id FOR UPDATE
                """, Map.of("families", families), UUID.class).size() != families.size()) {
            return false;
        }
        boolean reconciled = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT NOT EXISTS (
                    SELECT 1 FROM unnest(ARRAY[:families]::uuid[]) AS required(family_id)
                    LEFT JOIN catalog.recovery_fact_counter head ON head.family_id = required.family_id
                    LEFT JOIN catalog.bundle_reconciliation_progress progress
                        ON progress.component_family_id = required.family_id
                    WHERE head.last_sequence IS NULL OR progress.completed_sequence IS DISTINCT FROM head.last_sequence
                       OR progress.last_bundle_id IS NOT NULL
                ) AND NOT EXISTS (
                    SELECT 1 FROM catalog.bundle_dependency_blocker WHERE bundle_variant_id = :bundle
                )
                """, Map.of("families", dependencies.stream().map(d -> d.component().familyId()).distinct().toList(),
                "bundle", bundle.skuId()), Boolean.class));
        return reconciled && skuEligibility.isEligible(bundle, market, channel, true)
                && dependencies.stream().allMatch(d -> skuEligibility.isEligible(d.component(), market, channel, false));
    }
}
