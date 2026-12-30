package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.security.PimSupplierIntake.Grant;
import com.retail.pim.bootstrap.security.ReviewedSupplierMapping;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Approved fictional suppliers for the isolated intake lab. */
final class SyntheticSupplierFixtures {
    private static final String ISSUER = "https://synthetic-intake.example.invalid";

    static final List<Supplier> SUPPLIERS = List.of(
            new Supplier("reed-drinkware", "fillVolume", "volumeMetric", "capacity", Type.INTEGER, "mL", "500"),
            new Supplier("flint-fixtures", "span", "spanMetric", "width", Type.INTEGER, "mm", "620"),
            new Supplier("lichen-carry", "rainGuard", "hasRainGuard", "weatherResistant", Type.BOOLEAN, null, "true"));

    record Supplier(String name, String originalField, String revisedField, String target, Type type,
                    String unit, String value) {
        UUID id() {
            return syntheticId(name);
        }

        UUID evidenceId() {
            return syntheticId(name + "/evidence");
        }

        Actor actor() {
            return new Actor(ISSUER, "synthetic/" + name, ActorType.MACHINE);
        }

        Grant registration(UUID category) {
            return new Grant(actor(), id(), category, Set.of(evidenceId()));
        }

        Definition definition() {
            return new Definition(type, unit, true, unit == null ? null : BigDecimal.ONE, Set.of());
        }

        ReviewedSupplierMapping reviewedMapping(UUID category, int version) {
            return new ReviewedSupplierMapping(id(), category, 1, syntheticId(name + "/mapping"), version,
                    "synthetic-lab/taxonomy-steward", "REC-INT-003/synthetic/" + name + "/review-v" + version,
                    Map.of(version == 1 ? originalField : revisedField, target));
        }

        String attributes(String field, String sourceUnit) {
            String unitField = sourceUnit == null ? "" : ",\"unit\":\"" + sourceUnit + "\"";
            return "{\"" + field + "\":{\"value\":" + value + unitField + "}}";
        }

        String payload(String field, String sourceUnit) {
            return "{\"attributes\":" + attributes(field, sourceUnit) + "}";
        }
    }

    private SyntheticSupplierFixtures() {}

    private static UUID syntheticId(String key) {
        return UUID.nameUUIDFromBytes(("REC-INT-003/synthetic/" + key).getBytes(StandardCharsets.UTF_8));
    }
}
