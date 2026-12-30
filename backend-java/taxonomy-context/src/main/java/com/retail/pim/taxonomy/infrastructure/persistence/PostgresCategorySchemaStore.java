package com.retail.pim.taxonomy.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Schema;
import com.retail.pim.taxonomy.application.services.CategorySchemaService.Store;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresCategorySchemaStore implements Store {
    private static final TypeReference<Map<String, Definition>> DEFINITIONS = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PostgresCategorySchemaStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean lockCategory(UUID categoryId) {
        return !jdbc.queryForList("SELECT id FROM taxonomy.category_node WHERE id = ? FOR UPDATE",
                UUID.class, categoryId).isEmpty();
    }

    @Override
    public Optional<Schema> current(UUID categoryId) {
        return jdbc.query("""
                SELECT category_id, version, definitions FROM taxonomy.category_schema_version
                WHERE category_id = ? ORDER BY version DESC LIMIT 1
                """, this::read, categoryId).stream().findFirst();
    }

    @Override
    public Optional<Schema> find(UUID categoryId, long version) {
        return jdbc.query("""
                SELECT category_id, version, definitions FROM taxonomy.category_schema_version
                WHERE category_id = ? AND version = ?
                """, this::read, categoryId, version).stream().findFirst();
    }

    @Override
    public void insert(Schema schema) {
        try {
            jdbc.update("""
                    INSERT INTO taxonomy.category_schema_version (category_id, version, definitions)
                    VALUES (?, ?, ?::jsonb)
                    """, schema.categoryId(), schema.version(), json.writeValueAsString(schema.definitions()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot encode category schema", e);
        }
    }

    private Schema read(ResultSet row, int index) throws SQLException {
        try {
            return new Schema(row.getObject("category_id", UUID.class), row.getLong("version"),
                    json.readValue(row.getString("definitions"), DEFINITIONS));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot decode category schema", e);
        }
    }
}
