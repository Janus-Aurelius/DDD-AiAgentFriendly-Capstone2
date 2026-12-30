package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.retail.pim.shared.exceptions.DomainException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PostgresSupplierIntake {
    public enum Quarantine { EVIDENCE, MALFORMED, SCHEMA }

    public record Submission(UUID supplierId, UUID key, String externalCode, UUID categoryId,
                             long schemaVersion, UUID evidenceId, UUID correctsId, String rawPayload) {}

    public record Receipt(UUID id, Quarantine quarantine) {}

    public record Validated(UUID supplierId, String externalCode, UUID categoryId, long schemaVersion,
                            UUID evidenceId, String attributes) {}

    private final JdbcTemplate jdbc;

    public PostgresSupplierIntake(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Validated> validated(UUID id) {
        return jdbc.query("""
                SELECT supplier_id, external_code, category_id, schema_version, evidence_id, normalized_attributes::text
                FROM catalog.supplier_submission WHERE id = ? AND quarantine_reason IS NULL
                """, (row, index) -> new Validated(row.getObject(1, UUID.class), row.getString(2),
                row.getObject(3, UUID.class), row.getLong(4), row.getObject(5, UUID.class), row.getString(6)),
                id).stream().findFirst();
    }

    public Optional<Receipt> replay(Submission input) {
        return jdbc.query("""
                SELECT id, quarantine_reason,
                       (external_code = ? AND category_id = ? AND schema_version = ?
                        AND evidence_id IS NOT DISTINCT FROM ?::uuid AND corrects_id IS NOT DISTINCT FROM ?::uuid
                        AND raw_payload = ?) AS matches
                FROM catalog.supplier_submission WHERE supplier_id = ? AND submission_key = ?
                """, (row, index) -> {
                    if (!row.getBoolean("matches")) {
                        throw new DomainException("Supplier submission key is already in use");
                    }
                    return receipt(row, index);
                }, input.externalCode(), input.categoryId(), input.schemaVersion(), input.evidenceId(),
                input.correctsId(), input.rawPayload(), input.supplierId(), input.key()).stream().findFirst();
    }

    public boolean isCorrectionOfQuarantinedSubmission(Submission input) {
        return !jdbc.queryForList("""
                SELECT id FROM catalog.supplier_submission
                WHERE id = ? AND supplier_id = ? AND external_code = ? AND category_id = ?
                  AND quarantine_reason IS NOT NULL
                """, UUID.class, input.correctsId(), input.supplierId(), input.externalCode(), input.categoryId()).isEmpty();
    }

    public Receipt append(Submission input, String issuer, String subject, JsonNode normalized, Quarantine quarantine) {
        return append(input, issuer, subject, normalized, quarantine, null);
    }

    public Receipt append(Submission input, String issuer, String subject, JsonNode normalized, Quarantine quarantine,
                          JsonNode mappingEvidence) {
        return jdbc.query("""
                INSERT INTO catalog.supplier_submission
                    (id, supplier_id, submission_key, external_code, category_id, schema_version, evidence_id,
                     corrects_id, actor_issuer, actor_subject, raw_payload, normalized_attributes, quarantine_reason, mapping_evidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb)
                ON CONFLICT (supplier_id, submission_key) DO NOTHING
                RETURNING id, quarantine_reason
                """, this::receipt, UUID.randomUUID(), input.supplierId(), input.key(), input.externalCode(),
                input.categoryId(), input.schemaVersion(), input.evidenceId(), input.correctsId(), issuer, subject,
                input.rawPayload(), normalized == null ? null : normalized.toString(),
                quarantine == null ? null : quarantine.name(), mappingEvidence == null ? null : mappingEvidence.toString())
                .stream().findFirst().orElseGet(() -> replay(input).orElseThrow());
    }

    private Receipt receipt(ResultSet row, int index) throws SQLException {
        String reason = row.getString("quarantine_reason");
        return new Receipt(row.getObject("id", UUID.class), reason == null ? null : Quarantine.valueOf(reason));
    }
}
