package com.retail.pim.catalog.application.facades;

import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.VariantLifecycleState;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CatalogHoldTargetFactsReader implements CatalogHoldTargetFacts {
    private final ProductRepository products;

    private final JdbcTemplate jdbc;

    public CatalogHoldTargetFactsReader(ProductRepository products, JdbcTemplate jdbc) {
        this.products = products;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockFamily(UUID familyId) {
        return !jdbc.queryForList("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE", UUID.class, familyId)
                .isEmpty();
    }

    @Override
    public Optional<Target> find(UUID familyId, UUID skuId) {
        return products.findById(familyId).flatMap(family -> {
            boolean familyWithheld = family.getLifecycleState() == FamilyLifecycleState.FAMILY_SUSPENDED
                    || !family.getActiveSuspensionReasons().isEmpty();
            if (skuId == null) {
                return Optional.of(new Target(familyWithheld || family.getVariants().stream().anyMatch(this::withheld)));
            }
            return family.getVariants().stream().filter(sku -> sku.getId().equals(skuId)).findFirst()
                    .map(sku -> new Target(familyWithheld || withheld(sku)));
        });
    }

    private boolean withheld(Variant sku) {
        var state = sku.getLifecycleState();
        return state == VariantLifecycleState.SKU_SUSPENDED || state == VariantLifecycleState.SKU_RECALLED_LOT_HOLD
                || state == VariantLifecycleState.SKU_RESTRICTED || !sku.getActiveSuspensionReasons().isEmpty()
                || !sku.getSuspendedComponents().isEmpty();
    }
}
