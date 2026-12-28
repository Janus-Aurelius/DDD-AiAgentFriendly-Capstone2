package com.retail.pim.catalog.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryFacts;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.catalog.application.ports.ScopedPolicyPort.Decision;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.infrastructure.persistence.PostgresCatalogReleaseHistory;
import com.retail.pim.shared.exceptions.DomainException;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class CatalogReleaseRecorder {
    public record Publisher(String issuer, String subject) {}

    private final PostgresCatalogReleaseHistory history;
    private final ObjectMapper json;
    private final CatalogRecoveryFacts facts;

    public CatalogReleaseRecorder(PostgresCatalogReleaseHistory history, ObjectMapper json, CatalogRecoveryFacts facts) {
        this.history = history;
        this.json = json;
        this.facts = facts;
    }

    Release record(ProductFamily family, Map<UUID, Decision> evidence, String market, String channel, Publisher publisher) {
        var members = family.getVariants().stream().filter(Variant::isPublishable)
                .sorted(Comparator.comparing(Variant::getId)).toList();
        if (members.isEmpty() || evidence.size() != members.size()) {
            throw new DomainException("Release evidence must cover the exact membership");
        }
        var first = evidence.get(members.get(0).getId());
        if (first == null || first.schemaVersion() == null) {
            throw new DomainException("Release schema evidence is unavailable");
        }
        var payload = json.createObjectNode();
        payload.put("code", family.getCode());
        payload.put("name", family.getName());
        payload.put("description", family.getDescription());
        payload.put("familyRevision", family.getRevisionNumber());
        payload.set("localizedDescriptions", json.valueToTree(family.getLocalizedDescriptions()));
        payload.set("attributes", json.valueToTree(family.getAttributes()));
        var items = payload.putArray("members");
        for (Variant member : members) {
            var decision = evidence.get(member.getId());
            if (decision == null || decision.id() == null || !first.schemaVersion().equals(decision.schemaVersion())) {
                throw new DomainException("Release members must have decisions for the same schema version");
            }
            var item = items.addObject();
            item.put("id", member.getId().toString());
            item.put("sku", member.getSku());
            item.put("name", member.getName());
            item.put("revision", member.getPublishedVersion());
            item.put("decisionId", decision.id().toString());
            item.put("gtin", member.getGtin());
            item.put("fulfillmentMode", member.getFulfillmentMode());
            item.put("bestseller", member.isBestseller());
            item.put("displayPriority", member.getDisplayPriority());
            item.put("price", member.getPrice());
            item.put("currency", member.getCurrency());
            item.set("attributes", json.valueToTree(member.getAttributes()));
            item.set("dimensions", json.valueToTree(member.getDimensions()));
            item.set("assets", json.valueToTree(member.getDigitalAssets()));
        }
        var release = history.append(family.getId(), family.getCategoryId(), first.schemaVersion(), market, channel,
                publisher.issuer(), publisher.subject(), payload);
        facts.release(release, members.stream().map(member -> new CatalogRecoveryFacts.Member(
                member.getId(), member.getSku(), member.getPublishedVersion())).toList());
        return release;
    }
}
