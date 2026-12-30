package com.retail.pim.taxonomy.application.facades;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Taxonomy-owned immutable schemas and deterministic typed validation. */
public interface CategorySchemas {
    enum Type { TEXT, INTEGER, DECIMAL, BOOLEAN }
    enum Issue { UNKNOWN_SCHEMA, STALE_SCHEMA, UNKNOWN_ATTRIBUTE, REQUIRED, TYPE, UNIT, MINIMUM, ALLOWED_VALUE }

    record Definition(Type type, String unit, boolean required, BigDecimal minimum, Set<String> allowedValues) {
        public Definition {
            Objects.requireNonNull(type, "Attribute type is required");
            allowedValues = Set.copyOf(allowedValues);
            boolean numeric = type == Type.INTEGER || type == Type.DECIMAL;
            if ((!numeric && (unit != null || minimum != null))
                    || (unit != null && unit.isBlank())
                    || (minimum != null && type == Type.INTEGER && minimum.stripTrailingZeros().scale() > 0)
                    || (type != Type.TEXT && !allowedValues.isEmpty())) {
                throw new IllegalArgumentException("Invalid constraints for attribute type");
            }
        }
    }

    record Schema(UUID categoryId, long version, Map<String, Definition> definitions) {
        public Schema {
            definitions = Map.copyOf(definitions);
        }
    }

    record Value(Object value, String unit) {}

    record Violation(String attribute, Issue issue) {}

    Optional<Schema> current(UUID categoryId);

    Optional<Schema> find(UUID categoryId, long version);

    List<Violation> validateCurrent(UUID categoryId, long version, Map<String, Value> values);

    List<Violation> validateHistorical(UUID categoryId, long version, Map<String, Value> values);
}
