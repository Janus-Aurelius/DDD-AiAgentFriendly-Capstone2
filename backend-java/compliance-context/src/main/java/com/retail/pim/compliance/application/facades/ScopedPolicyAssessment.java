package com.retail.pim.compliance.application.facades;

import com.retail.pim.catalog.application.ports.ScopedPolicyPort;
import com.retail.pim.compliance.application.services.ComplianceEngine;
import com.retail.pim.compliance.application.services.ScopedHoldService;
import com.retail.pim.compliance.domain.model.ScopedHold.Scope;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository.HoldVersion;
import com.retail.pim.taxonomy.application.facades.CategorySchemas;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScopedPolicyAssessment implements ScopedPolicyPort {
    public record ReleaseEvidence(long schemaVersion, List<HoldVersion> holds) {
        public ReleaseEvidence {
            holds = List.copyOf(holds);
        }
    }

    public record ReleasedMember(UUID decisionId, UUID familyId, UUID categoryId, UUID skuId,
                                 long skuVersion, long schemaVersion, String market, String channel) {}

    public interface Journal {
        void record(UUID id, Request request, ComplianceEngine.Assessment assessment, ReleaseEvidence release);

        boolean matches(ReleasedMember member, List<TaxonomyRuleFacts.Rule> rules, List<HoldVersion> holds);
    }

    private final ComplianceEngine engine;
    private final Journal journal;
    private final TaxonomyReleaseReadGuard releaseReadGuard;
    private final CategorySchemas schemas;
    private final ScopedHoldService holds;
    private final TaxonomyRuleFacts taxonomy;

    public ScopedPolicyAssessment(ComplianceEngine engine, Journal journal, TaxonomyReleaseReadGuard releaseReadGuard,
                                  CategorySchemas schemas, ScopedHoldService holds, TaxonomyRuleFacts taxonomy) {
        this.engine = engine;
        this.journal = journal;
        this.releaseReadGuard = releaseReadGuard;
        this.schemas = schemas;
        this.holds = holds;
        this.taxonomy = taxonomy;
    }

    @Override
    @Transactional
    public Decision assess(Request request) {
        var normalized = normalize(request);
        return normalized == null ? unavailable() : evaluateAndRecord(normalized, null);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Decision assessForReleaseCommit(Request request) {
        var target = normalize(request);
        if (target == null || target.kind() != Kind.RELEASE || target.skuId() == null || target.skuVersion() == null
                || !target.skuId().equals(target.subjectId())) {
            return unavailable();
        }

        // Keep lock ordering consistent with the command's family-level restriction check.
        var holdVersions = holds.releaseVersions(new Scope(target.familyId(), target.skuId(), null,
                target.market(), target.channel()));
        releaseReadGuard.pinCurrentPolicy();
        var schema = schemas.current(target.categoryId()).orElse(null);
        if (schema == null) {
            return unavailable();
        }
        var values = new HashMap<String, CategorySchemas.Value>();
        for (var entry : target.attributes().entrySet()) {
            var value = entry.getValue();
            Object raw = value.getValue();
            boolean recognized = switch (value.getType()) {
                case STRING -> raw instanceof String;
                case NUMBER -> raw instanceof Number;
                case BOOLEAN -> raw instanceof Boolean;
                case JSON, LOCALIZED_STRING -> false;
            };
            if (!recognized) {
                return unavailable();
            }
            values.put(entry.getKey(), new CategorySchemas.Value(raw, value.getUnit()));
        }
        if (!schemas.validateCurrent(target.categoryId(), schema.version(), values).isEmpty()) {
            return new Decision(null, Outcome.BLOCKED);
        }
        return evaluateAndRecord(target, new ReleaseEvidence(schema.version(), holdVersions));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isCurrent(ReleasedMember member) {
        var holdVersions = holds.releaseVersions(new Scope(member.familyId(), member.skuId(), null,
                member.market(), member.channel()));
        releaseReadGuard.pinCurrentPolicy();
        var current = schemas.current(member.categoryId()).orElse(null);
        if (current == null || current.version() != member.schemaVersion()) {
            return false;
        }
        var path = taxonomy.categoryPath(member.categoryId());
        if (path.isEmpty()) {
            return false;
        }
        var rules = taxonomy.applicableRules(path, member.market(), member.channel());
        return !rules.isEmpty() && journal.matches(member, rules, holdVersions);
    }

    private Decision evaluateAndRecord(Request target, ReleaseEvidence release) {
        var assessment = engine.assessScoped(target);
        UUID id = UUID.randomUUID();
        journal.record(id, target, assessment, release);
        return new Decision(id, assessment.outcome(), release == null ? null : release.schemaVersion());
    }

    private static Request normalize(Request request) {
        String market = scope(request.market());
        String channel = scope(request.channel());
        if (request.kind() == null || request.familyId() == null || request.subjectId() == null
                || request.categoryId() == null || request.contentVersion() < 0 || market == null || channel == null) {
            return null;
        }
        return new Request(request.kind(), request.familyId(), request.subjectId(), request.categoryId(),
                request.contentVersion(), request.skuId(), request.skuVersion(), market, channel, request.attributes());
    }

    private static Decision unavailable() {
        return new Decision(null, Outcome.UNAVAILABLE);
    }

    private static String scope(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return "ALL".equals(normalized) || "GLOBAL".equals(normalized) ? null : normalized;
    }
}
