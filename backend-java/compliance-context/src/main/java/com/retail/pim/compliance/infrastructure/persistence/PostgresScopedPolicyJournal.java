package com.retail.pim.compliance.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Request;
import com.retail.pim.compliance.application.facades.ScopedPolicyAssessment.Journal;
import com.retail.pim.compliance.application.facades.ScopedPolicyAssessment.ReleaseEvidence;
import com.retail.pim.compliance.application.services.ComplianceEngine.Assessment;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresScopedPolicyJournal implements Journal {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PostgresScopedPolicyJournal(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void record(UUID id, Request request, Assessment assessment, ReleaseEvidence release) {
        try {
            jdbc.update("""
                    INSERT INTO compliance.scoped_policy_assessment
                        (id, subject_kind, family_id, subject_id, category_id, content_version,
                         sku_id, sku_version, market, channel, outcome, rules, schema_version, release_policy, hold_versions)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, ?::jsonb)
                    """, id, request.kind().name(), request.familyId(), request.subjectId(), request.categoryId(),
                    request.contentVersion(), request.skuId(), request.skuVersion(), request.market(), request.channel(),
                    assessment.outcome().name(), json.writeValueAsString(assessment.rules()),
                    release == null ? null : release.schemaVersion(),
                    release == null ? null : json.writeValueAsString(assessment.policy()),
                    release == null ? null : json.writeValueAsString(release.holds()));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot encode scoped policy evidence", failure);
        }
    }
}
