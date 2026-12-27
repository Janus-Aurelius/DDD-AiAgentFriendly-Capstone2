package com.retail.pim.catalog.application.services;

import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** Catalog transaction for a manual draft accepted by the trusted command adapter. */
public class AuditedDraftCreation {
    public record Decision(UUID id, String issuer, String subject, String policyVersion,
                           UUID familyId, UUID categoryId, long resultVersion) {}

    public interface Journal {
        void record(Decision decision);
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
}
