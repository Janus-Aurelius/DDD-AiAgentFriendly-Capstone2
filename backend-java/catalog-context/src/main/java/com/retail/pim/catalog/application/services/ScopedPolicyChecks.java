package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.application.ports.ScopedPolicyPort;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Decision;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Kind;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Outcome;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Request;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.catalog.domain.repository.VariantRevisionRepository;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal preflight entry points. Assessment does not approve, promote or publish. */
@Service
@Transactional
public class ScopedPolicyChecks {
    private final ProductRepository products;
    private final VariantRevisionRepository revisions;
    private final Optional<ScopedPolicyPort> policy;

    public ScopedPolicyChecks(ProductRepository products, VariantRevisionRepository revisions,
                              Optional<ScopedPolicyPort> policy) {
        this.products = products;
        this.revisions = revisions;
        this.policy = policy;
    }

    public Decision assessRevision(UUID revisionId, String market, String channel) {
        if (policy.isEmpty()) {
            return unavailable();
        }
        var revision = revisions.findById(revisionId).orElse(null);
        if (revision == null) {
            return unavailable();
        }
        var family = products.findByVariantId(revision.getVariantId()).orElse(null);
        if (family == null) {
            return unavailable();
        }
        var variant = family.getVariants().stream()
                .filter(candidate -> revision.getVariantId().equals(candidate.getId())).findFirst().orElse(null);
        if (variant == null || variant.getPublishedVersion() != revision.getBaseVersion()) {
            return unavailable();
        }
        var facts = new HashMap<>(family.getAttributes());
        facts.putAll(variant.getAttributes());
        facts.putAll(revision.getRemediatedAttributes());
        return policy.get().assess(new Request(Kind.REVISION, family.getId(), revision.getId(),
                family.getCategoryId(), family.getVersion(), variant.getId(), revision.getBaseVersion(), market, channel, facts));
    }

    public Decision assessFamilyRelease(UUID familyId, String market, String channel) {
        if (policy.isEmpty()) {
            return unavailable();
        }
        return products.findById(familyId)
                .map(family -> policy.get().assess(new Request(Kind.RELEASE, family.getId(), family.getId(),
                        family.getCategoryId(), family.getVersion(), null, null, market, channel, family.getAttributes())))
                .orElseGet(ScopedPolicyChecks::unavailable);
    }

    public Map<UUID, Decision> requireReleaseCandidates(ProductFamily family, String market, String channel) {
        var candidates = family.getVariants().stream().filter(Variant::isPublishable).toList();
        if (policy.isEmpty() || candidates.isEmpty()) {
            throw new DomainException("Release policy assessment is unavailable");
        }
        var decisions = new LinkedHashMap<UUID, Decision>();
        for (Variant candidate : candidates) {
            var facts = new HashMap<>(family.getAttributes());
            facts.putAll(candidate.getAttributes());
            var decision = policy.get().assessForReleaseCommit(new Request(Kind.RELEASE, family.getId(), candidate.getId(),
                    family.getCategoryId(), family.getVersion(), candidate.getId(), candidate.getPublishedVersion(), market, channel, facts));
            if (decision.outcome() != Outcome.PASS) {
                throw new DomainException("Release policy assessment did not pass");
            }
            decisions.put(candidate.getId(), decision);
        }
        return decisions;
    }

    private static Decision unavailable() {
        return new Decision(null, Outcome.UNAVAILABLE);
    }
}
