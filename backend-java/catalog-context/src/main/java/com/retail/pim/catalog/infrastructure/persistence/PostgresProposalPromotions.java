package com.retail.pim.catalog.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.config.JsonbConverters.AttributeMapConverter;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ProposalConflict;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class PostgresProposalPromotions {
    public record Reviewed(UUID proposalId, UUID decisionId, Target target, String market, String channel) {}
    public record Receipt(UUID proposalId, long familyVersion) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AttributeMapConverter attributes = new AttributeMapConverter();

    public PostgresProposalPromotions(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public boolean lockFamily(UUID id) {
        return !jdbc.queryForList("SELECT id FROM catalog.product_family WHERE id = ? FOR UPDATE", UUID.class, id).isEmpty();
    }

    public Optional<Receipt> replay(String issuer, String subject, UUID key, Reviewed reviewed) {
        return jdbc.query("""
                SELECT proposal_id, result_family_version, request = ?::jsonb AS matches
                FROM catalog.proposal_promotion WHERE actor_issuer = ? AND actor_subject = ? AND operation_key = ?
                """, (row, index) -> {
                    if (!row.getBoolean("matches")) {
                        throw conflict();
                    }
                    return new Receipt(row.getObject("proposal_id", UUID.class), row.getLong("result_family_version"));
                }, json.valueToTree(reviewed).toString(), issuer, subject, key).stream().findFirst();
    }

    public Optional<Map<String, AttributeValue>> approvedDiff(Reviewed reviewed) {
        var target = reviewed.target();
        return jdbc.query("""
                SELECT p.field_diff FROM catalog.proposal_submission p
                JOIN catalog.proposal_review r ON r.proposal_id = p.id
                WHERE p.id = ? AND r.id = ? AND r.outcome = 'APPROVED' AND r.prior_fields IS NOT NULL
                  AND p.family_id = ? AND p.sku_id = ? AND p.category_id = ?
                  AND p.family_version = ? AND p.sku_version = ? AND p.schema_version = ?
                  AND NOT EXISTS (SELECT 1 FROM catalog.proposal_promotion o WHERE o.proposal_id = p.id)
                """, (row, index) -> attributes.convertToEntityAttribute(row.getString("field_diff")),
                reviewed.proposalId(), reviewed.decisionId(), target.familyId(), target.skuId(), target.categoryId(),
                target.familyVersion(), target.skuVersion(), target.schemaVersion()).stream().findFirst();
    }

    public Receipt record(Reviewed reviewed, String issuer, String subject, UUID key, String grantPolicy,
                          UUID assessmentId, long familyVersion) {
        int inserted = jdbc.update("""
                INSERT INTO catalog.proposal_promotion
                    (proposal_id, review_id, actor_issuer, actor_subject, operation_key, request,
                     grant_policy_version, assessment_id, result_family_version)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, reviewed.proposalId(), reviewed.decisionId(), issuer, subject, key,
                json.valueToTree(reviewed).toString(), grantPolicy, assessmentId, familyVersion);
        if (inserted != 1) {
            throw conflict();
        }
        return new Receipt(reviewed.proposalId(), familyVersion);
    }

    public static ProposalConflict conflict() {
        return new ProposalConflict("Proposal promotion conflicts with the current state. Refresh and request review.");
    }
}
