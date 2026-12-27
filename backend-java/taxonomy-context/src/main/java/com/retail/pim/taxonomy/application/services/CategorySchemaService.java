package com.retail.pim.taxonomy.application.services;

import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CategorySchemaService implements CategorySchemas {
    public interface Store {
        boolean lockCategory(UUID categoryId);
        Optional<Schema> current(UUID categoryId);
        Optional<Schema> find(UUID categoryId, long version);
        void insert(Schema schema);
    }

    private final Store store;

    public CategorySchemaService(Store store) {
        this.store = store;
    }

    /** Trusted internal publication command. Version zero denotes the absence of a prior schema. */
    @Transactional
    public Schema publish(UUID categoryId, long expectedVersion, Map<String, Definition> definitions) {
        var fields = Map.copyOf(definitions);
        if (fields.isEmpty() || fields.keySet().stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Schema requires named attribute definitions");
        }
        if (!store.lockCategory(categoryId)) {
            throw new DomainException("Category unavailable for schema publication");
        }
        long currentVersion = current(categoryId).map(Schema::version).orElse(0L);
        if (currentVersion != expectedVersion) {
            throw new DomainException("Category schema version conflict");
        }
        var next = new Schema(categoryId, Math.addExact(currentVersion, 1), fields);
        store.insert(next);
        return next;
    }

    @Override
    public Optional<Schema> current(UUID categoryId) {
        return store.current(categoryId);
    }

    @Override
    public Optional<Schema> find(UUID categoryId, long version) {
        return store.find(categoryId, version);
    }

    @Override
    public List<Violation> validateCurrent(UUID categoryId, long version, Map<String, Value> values) {
        var schema = current(categoryId);
        if (schema.isEmpty()) {
            return List.of(new Violation(null, Issue.UNKNOWN_SCHEMA));
        }
        if (schema.get().version() != version) {
            return List.of(new Violation(null, Issue.STALE_SCHEMA));
        }
        return validate(schema.get(), values);
    }

    @Override
    public List<Violation> validateHistorical(UUID categoryId, long version, Map<String, Value> values) {
        return find(categoryId, version).map(schema -> validate(schema, values))
                .orElseGet(() -> List.of(new Violation(null, Issue.UNKNOWN_SCHEMA)));
    }

    private static List<Violation> validate(Schema schema, Map<String, Value> values) {
        var issues = new ArrayList<Violation>();
        for (String field : values.keySet().stream().sorted().toList()) {
            if (!schema.definitions().containsKey(field)) {
                issues.add(new Violation(field, Issue.UNKNOWN_ATTRIBUTE));
            }
        }
        for (String field : schema.definitions().keySet().stream().sorted().toList()) {
            Definition definition = schema.definitions().get(field);
            Value value = values.get(field);
            Issue issue = issue(definition, value);
            if (issue != null) {
                issues.add(new Violation(field, issue));
            }
        }
        return List.copyOf(issues);
    }

    private static Issue issue(Definition definition, Value value) {
        if (value == null || value.value() == null) {
            return definition.required() ? Issue.REQUIRED : null;
        }
        Object raw = value.value();
        BigDecimal numeric = decimal(raw);
        boolean validType = switch (definition.type()) {
            case TEXT -> raw instanceof String;
            case BOOLEAN -> raw instanceof Boolean;
            case DECIMAL -> numeric != null;
            case INTEGER -> numeric != null && numeric.stripTrailingZeros().scale() <= 0;
        };
        if (!validType) {
            return Issue.TYPE;
        }
        if (!Objects.equals(definition.unit(), value.unit())) {
            return Issue.UNIT;
        }
        if (definition.minimum() != null && numeric.compareTo(definition.minimum()) < 0) {
            return Issue.MINIMUM;
        }
        if (!definition.allowedValues().isEmpty() && !definition.allowedValues().contains(raw)) {
            return Issue.ALLOWED_VALUE;
        }
        return null;
    }

    private static BigDecimal decimal(Object raw) {
        if (raw instanceof BigDecimal decimal) {
            return decimal;
        }
        if (raw instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long) {
            return BigDecimal.valueOf(((Number) raw).longValue());
        }
        if (raw instanceof Double d && Double.isFinite(d)) {
            return BigDecimal.valueOf(d);
        }
        if (raw instanceof Float f && Float.isFinite(f)) {
            return new BigDecimal(f.toString());
        }
        return null;
    }
}
