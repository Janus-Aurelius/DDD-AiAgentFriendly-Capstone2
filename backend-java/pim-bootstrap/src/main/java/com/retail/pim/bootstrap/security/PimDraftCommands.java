package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.application.services.AuditedDraftCreation.Decision;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.Assert;

/** Opt-in command adapter for trusted lab runtimes. Grants are installed by the operator. */
public final class PimDraftCommands {
    private static final Logger LOG = LoggerFactory.getLogger(PimDraftCommands.class);

    public record Grant(Actor actor, UUID categoryId, Set<String> draftAttributes) {
        public Grant {
            Assert.notNull(actor, "Draft grant requires an actor");
            Assert.notNull(categoryId, "Draft grant requires a category");
            draftAttributes = Set.copyOf(draftAttributes);
        }
    }

    private final PimJwtIdentity identity;
    private final AuditedDraftCreation drafts;
    private final String policyVersion;
    private final List<Grant> grants;

    public PimDraftCommands(PimJwtIdentity identity, AuditedDraftCreation drafts,
                            String policyVersion, List<Grant> grants) {
        Assert.hasText(policyVersion, "Draft grant policy version is required");
        this.identity = identity;
        this.drafts = drafts;
        this.policyVersion = policyVersion;
        this.grants = List.copyOf(grants);
    }

    public Decision create(JwtAuthenticationToken authentication, CreateDraftProductCommand requested) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        var attributes = requested.attributes() == null
                ? Map.<String, AttributeValue>of()
                : Map.copyOf(requested.attributes());
        if (actor.type() != ActorType.HUMAN || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))
                || requested.vendorItemId() != null
                || grants.stream().noneMatch(grant -> grant.actor().equals(actor)
                        && grant.categoryId().equals(requested.categoryId())
                        && grant.draftAttributes().containsAll(attributes.keySet()))) {
            throw denied();
        }
        var command = new CreateDraftProductCommand(requested.code(), requested.name(), requested.description(),
                requested.categoryId(), attributes, null);
        return drafts.create(command, actor.issuer(), actor.subject(), policyVersion);
    }

    private AccessDeniedException denied() {
        LOG.info("PIM manual draft command denied by policy {}", policyVersion);
        return new AccessDeniedException("Draft command is not permitted");
    }
}
