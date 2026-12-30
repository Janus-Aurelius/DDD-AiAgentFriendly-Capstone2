package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.shared.exceptions.DomainException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PostgresProposalSubmissions {
    public record Principal(String issuer, String subject, String type) {}

    public record Target(UUID familyId, UUID skuId, UUID categoryId, long familyVersion,
                         long skuVersion, long schemaVersion) {}

    public record Evidence(UUID id, String source, UUID runId) {}

    public record Submission(Principal actor, UUID key, Target target, Evidence evidence,
                             Map<String, AttributeValue> diff, BigDecimal confidence) {
        public Submission {
            diff = Map.copyOf(diff);
        }
    }

    public record Receipt(UUID id, String status) {}

    public static final class ProposalConflict extends DomainException {
        public ProposalConflict(String message) {
            super(message);
        }
    }

    public record ReviewSubject(Principal submitter, Target target, UUID evidenceId, Set<String> fields) {
        public ReviewSubject {
            fields = Set.copyOf(fields);
        }
    }

    public enum PriorSource { FAMILY, SKU, ABSENT }

    public record PriorField(PriorSource source, AttributeValue value) {}

    public enum Outcome { APPROVED, REJECTED }

    public record ReviewReceipt(UUID id, UUID proposalId, Outcome outcome) {}

    public record EvidenceView(UUID proposalId, UUID evidenceId, String source, UUID runId, JsonNode fields, BigDecimal confidence,
                               String status) {
        public EvidenceView {
            fields = fields.deepCopy();
        }

        @Override
        public JsonNode fields() {
            return fields.deepCopy();
        }
    }

    public enum Status { PENDING_REVIEW, APPROVED, REJECTED, PROMOTED }

    public Optional<Status> status(UUID proposalId, Target target, Principal owner) {
        return jdbc.query("""
                SELECT CASE WHEN promoted.proposal_id IS NOT NULL THEN 'PROMOTED'
                            ELSE coalesce(review.outcome, p.status) END
                FROM catalog.proposal_submission p
                LEFT JOIN catalog.proposal_review review ON review.proposal_id = p.id
                LEFT JOIN catalog.proposal_promotion promoted ON promoted.proposal_id = p.id
                WHERE p.id = ? AND p.family_id = ? AND p.sku_id = ? AND p.category_id = ?
                  AND p.family_version = ? AND p.sku_version = ? AND p.schema_version = ?
                  AND p.actor_issuer = ? AND p.actor_subject = ? AND p.actor_type = ?
                """, (row, index) -> Status.valueOf(row.getString(1)), proposalId, target.familyId(), target.skuId(),
                target.categoryId(), target.familyVersion(), target.skuVersion(), target.schemaVersion(),
                owner.issuer(), owner.subject(), owner.type()).stream().findFirst();
    }

    public enum ReadFailure { DENIED, UNAVAILABLE }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PostgresProposalSubmissions(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public boolean pinFamily(UUID familyId) {
        return !jdbc.queryForList("SELECT id FROM catalog.product_family WHERE id = ? FOR SHARE", UUID.class, familyId)
                .isEmpty();
    }

    public Optional<Receipt> replay(Submission submission) {
        var actor = submission.actor();
        var target = submission.target();
        var evidence = submission.evidence();
        return jdbc.query("""
                SELECT id, status, (family_id = ? AND sku_id = ? AND category_id = ? AND family_version = ?
                    AND sku_version = ? AND schema_version = ? AND evidence_id = ? AND source = ?
                    AND run_id = ? AND field_diff = ?::jsonb AND confidence IS NOT DISTINCT FROM ?::numeric) AS matches
                FROM catalog.proposal_submission
                WHERE actor_issuer = ? AND actor_subject = ? AND actor_type = ? AND submission_key = ?
                """, (row, index) -> {
                    if (!row.getBoolean("matches")) {
                        throw new ProposalConflict("Proposal submission key is already in use");
                    }
                    return new Receipt(row.getObject("id", UUID.class), row.getString("status"));
                }, target.familyId(), target.skuId(), target.categoryId(), target.familyVersion(), target.skuVersion(),
                target.schemaVersion(), evidence.id(), evidence.source(), evidence.runId(), diff(submission), submission.confidence(),
                actor.issuer(), actor.subject(), actor.type(), submission.key()).stream().findFirst();
    }

    public Receipt append(Submission submission) {
        var actor = submission.actor();
        var target = submission.target();
        var evidence = submission.evidence();
        return jdbc.query("""
                INSERT INTO catalog.proposal_submission
                    (id, actor_issuer, actor_subject, actor_type, submission_key, family_id, sku_id, category_id,
                     family_version, sku_version, schema_version, evidence_id, source, run_id, field_diff, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT (actor_issuer, actor_subject, actor_type, submission_key) DO NOTHING
                RETURNING id, status
                """, (row, index) -> new Receipt(row.getObject("id", UUID.class), row.getString("status")),
                UUID.randomUUID(), actor.issuer(), actor.subject(), actor.type(), submission.key(), target.familyId(),
                target.skuId(), target.categoryId(), target.familyVersion(), target.skuVersion(), target.schemaVersion(),
                evidence.id(), evidence.source(), evidence.runId(), diff(submission), submission.confidence())
                .stream().findFirst().orElseGet(() -> replay(submission).orElseThrow());
    }

    public Optional<ReviewSubject> reviewSubject(UUID proposalId) {
        return jdbc.query("""
                SELECT actor_issuer, actor_subject, actor_type, family_id, sku_id, category_id, family_version,
                       sku_version, schema_version, evidence_id,
                       ARRAY(SELECT jsonb_object_keys(field_diff)) AS fields
                FROM catalog.proposal_submission WHERE id = ?
                """, (row, index) -> new ReviewSubject(
                new Principal(row.getString("actor_issuer"), row.getString("actor_subject"), row.getString("actor_type")),
                new Target(row.getObject("family_id", UUID.class), row.getObject("sku_id", UUID.class),
                        row.getObject("category_id", UUID.class), row.getLong("family_version"),
                        row.getLong("sku_version"), row.getLong("schema_version")),
                row.getObject("evidence_id", UUID.class),
                Set.of((String[]) row.getArray("fields").getArray())), proposalId).stream().findFirst();
    }

    public ReviewReceipt recordReview(UUID proposalId, String issuer, String subject, Outcome outcome, String policyVersion,
                                      Map<String, PriorField> priorFields) {
        return jdbc.query("""
                INSERT INTO catalog.proposal_review
                    (id, proposal_id, reviewer_issuer, reviewer_subject, outcome, grant_policy_version, prior_fields)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (proposal_id) DO NOTHING
                RETURNING id
                """, (row, index) -> new ReviewReceipt(row.getObject("id", UUID.class), proposalId, outcome),
                UUID.randomUUID(), proposalId, issuer, subject, outcome.name(), policyVersion, json.valueToTree(priorFields).toString())
                .stream().findFirst().orElseThrow(() -> new ProposalConflict("Proposal already has a review decision"));
    }

    public Optional<EvidenceView> evidence(UUID proposalId, Target target, UUID evidenceId, Set<String> fields) {
        return jdbc.query("""
                SELECT p.id, p.evidence_id, p.source, p.run_id, p.confidence,
                    coalesce(r.outcome, p.status) AS effective_status,
                    coalesce((SELECT jsonb_object_agg(entry.key, entry.value)
                              FROM jsonb_each(p.field_diff) entry
                              WHERE jsonb_exists(?::jsonb, entry.key)), '{}'::jsonb) AS visible_fields
                FROM catalog.proposal_submission p
                LEFT JOIN catalog.proposal_review r ON r.proposal_id = p.id
                WHERE p.id = ? AND p.evidence_id = ? AND p.family_id = ? AND p.sku_id = ? AND p.category_id = ?
                  AND p.family_version = ? AND p.sku_version = ? AND p.schema_version = ?
                """, (row, index) -> {
                    try {
                        return new EvidenceView(row.getObject("id", UUID.class), row.getObject("evidence_id", UUID.class),
                                row.getString("source"), row.getObject("run_id", UUID.class),
                                json.readTree(row.getString("visible_fields")), row.getBigDecimal("confidence"),
                                row.getString("effective_status"));
                    } catch (JsonProcessingException invalid) {
                        throw new org.springframework.dao.DataRetrievalFailureException("Evidence projection is unavailable", invalid);
                    }
                }, json.valueToTree(fields).toString(), proposalId, evidenceId, target.familyId(), target.skuId(),
                target.categoryId(), target.familyVersion(), target.skuVersion(), target.schemaVersion())
                .stream().findFirst();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordEvidenceReadFailure(Principal principal, ReadFailure reason) {
        jdbc.update("""
                INSERT INTO catalog.evidence_read_failure (id, actor_issuer, actor_subject, actor_type, reason)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), principal == null ? null : principal.issuer(),
                principal == null ? null : principal.subject(), principal == null ? null : principal.type(), reason.name());
    }

    private String diff(Submission submission) {
        return json.valueToTree(submission.diff()).toString();
    }
}
