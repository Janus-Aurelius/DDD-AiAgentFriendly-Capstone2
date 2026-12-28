package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.shared.exceptions.DomainException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresCatalogReleaseHistory implements CatalogReleaseHistory {
    private final JdbcTemplate jdbc;
    private final ObjectReader json;

    public PostgresCatalogReleaseHistory(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    /** Called by a trusted publication assembly in the same transaction as the family write. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Release append(UUID familyId, UUID categoryId, long schemaVersion, String market, String channel,
                          String issuer, String subject, JsonNode content) {
        Objects.requireNonNull(categoryId, "Release category required");
        if (schemaVersion < 1 || content == null || !content.isObject()) {
            throw new IllegalArgumentException("Release requires a schema version and a content object");
        }
        String marketCode = scope(market);
        String channelCode = scope(channel);
        String publisherIssuer = required(issuer);
        String publisherSubject = required(subject);
        if (jdbc.queryForList("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE", UUID.class, familyId)
                .isEmpty()) {
            throw new DomainException("Family unavailable for release history");
        }

        long version = jdbc.queryForObject("""
                SELECT coalesce(max(release_version), 0) + 1 FROM catalog.family_release WHERE family_id = ?
                """, Long.class, familyId);
        return jdbc.queryForObject("""
                INSERT INTO catalog.family_release
                    (release_id, family_id, release_version, category_id, schema_version, market, channel,
                     publisher_issuer, publisher_subject, payload)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                RETURNING *
                """, this::read, UUID.randomUUID(), familyId, version, categoryId, schemaVersion, marketCode,
                channelCode, publisherIssuer, publisherSubject, content.toString());
    }

    @Override
    public Optional<Release> current(UUID familyId, String market, String channel) {
        return jdbc.query("""
                SELECT * FROM catalog.family_release WHERE family_id = ? AND market = ? AND channel = ?
                ORDER BY release_version DESC LIMIT 1
                """, this::read, familyId, scope(market), scope(channel)).stream().findFirst();
    }

    @Override
    public Optional<Release> find(UUID familyId, long version) {
        return jdbc.query("""
                SELECT * FROM catalog.family_release WHERE family_id = ? AND release_version = ?
                """, this::read, familyId, version).stream().findFirst();
    }

    private Release read(ResultSet row, int index) throws SQLException {
        try {
            return new Release(row.getObject("release_id", UUID.class), row.getObject("family_id", UUID.class),
                    row.getLong("release_version"), row.getObject("category_id", UUID.class),
                    row.getLong("schema_version"), row.getString("market"), row.getString("channel"),
                    row.getString("publisher_issuer"), row.getString("publisher_subject"),
                    json.readTree(row.getString("payload")));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot read immutable release content", failure);
        }
    }

    private static String scope(String value) {
        String code = required(value).strip().toUpperCase(Locale.ROOT);
        if ("GLOBAL".equals(code) || "ALL".equals(code)) {
            throw new IllegalArgumentException("Release requires explicit market and channel");
        }
        return code;
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Release scope and publisher attribution are required");
        }
        return value;
    }
}
