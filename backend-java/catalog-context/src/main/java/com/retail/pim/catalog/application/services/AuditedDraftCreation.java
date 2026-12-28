package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** Catalog transaction for a manual draft accepted by the trusted command adapter. */
public class AuditedDraftCreation {
    public record Decision(UUID id, String issuer, String subject, String policyVersion,
                           UUID familyId, UUID categoryId, long resultVersion) {}

    public record EditDecision(UUID id, String issuer, String subject, String policyVersion,
                               UUID familyId, UUID categoryId, long expectedVersion, long resultVersion) {}

    public interface Journal {
        void record(Decision decision);
        void record(EditDecision decision);
    }

    private final ProductLifecycleService lifecycle;
    private final Journal journal;

    public AuditedDraftCreation(ProductLifecycleService lifecycle, Journal journal) {
        this.lifecycle = lifecycle;
        this.journal = journal;
    }

    @Transactional
    public Decision create(CreateDraftProductCommand command, String issuer, String subject, String policyVersion) {
        var draft = lifecycle.createDraftProduct(command);
        var decision = new Decision(UUID.randomUUID(), issuer, subject, policyVersion,
                draft.getId(), draft.getCategoryId(), draft.getVersion());
        journal.record(decision);
        return decision;
    }

    @Transactional
    public EditDecision edit(UUID familyId, Set<UUID> categories, long expectedVersion,
                             Map<String, AttributeValue> fields, String issuer, String subject, String policyVersion) {
        var draft = lifecycle.editAuthorizedDraft(familyId, categories, expectedVersion, fields);
        var decision = new EditDecision(UUID.randomUUID(), issuer, subject, policyVersion, familyId,
                draft.getCategoryId(), expectedVersion, draft.getVersion());
        journal.record(decision);
        return decision;
    }
}
