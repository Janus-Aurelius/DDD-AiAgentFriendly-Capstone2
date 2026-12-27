package com.retail.pim.compliance.application.facades;

import com.retail.pim.catalog.application.ports.ScopedPolicyPort;
import com.retail.pim.compliance.application.services.ComplianceEngine;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScopedPolicyAssessment implements ScopedPolicyPort {
    public interface Journal {
        void record(UUID id, Request request, ComplianceEngine.Assessment assessment);
    }

    private final ComplianceEngine engine;
    private final Journal journal;

    public ScopedPolicyAssessment(ComplianceEngine engine, Journal journal) {
        this.engine = engine;
        this.journal = journal;
    }

    @Override
    @Transactional
    public Decision assess(Request request) {
        String market = scope(request.market());
        String channel = scope(request.channel());
        if (request.kind() == null || request.familyId() == null || request.subjectId() == null
                || request.categoryId() == null || request.contentVersion() < 0 || market == null || channel == null) {
            return new Decision(null, Outcome.UNAVAILABLE);
        }
        var normalized = new Request(request.kind(), request.familyId(), request.subjectId(), request.categoryId(),
                request.contentVersion(), request.skuId(), request.skuVersion(), market, channel, request.attributes());
        var assessment = engine.assessScoped(normalized);
        UUID id = UUID.randomUUID();
        journal.record(id, normalized, assessment);
        return new Decision(id, assessment.outcome());
    }

    private static String scope(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return "ALL".equals(normalized) || "GLOBAL".equals(normalized) ? null : normalized;
    }
}
