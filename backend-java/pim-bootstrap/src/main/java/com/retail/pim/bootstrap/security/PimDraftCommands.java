package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.application.services.AuditedDraftCreation.Decision;
import com.retail.pim.catalog.application.services.AuditedDraftCreation.EditDecision;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import com.retail.pim.catalog.application.services.ProductLifecycleService.DraftTargetUnavailable;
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

    public record EditGrant(Actor actor, UUID familyId, UUID categoryId, Set<String> draftAttributes) {
        public EditGrant {
            Assert.notNull(actor, "Edit grant requires an actor");
            Assert.notNull(familyId, "Edit grant requires a family");
            Assert.notNull(categoryId, "Edit grant requires a category");
            draftAttributes = Set.copyOf(draftAttributes);
        }
    }

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final AuditedDraftCreation drafts;
    private final String policyVersion;
    private final Map<UUID, Set<String>> protectedFields;
    private final List<Grant> grants;
    private final List<EditGrant> edits;

    public PimDraftCommands(PimJwtIdentity identity, PimCommandFailures failures, AuditedDraftCreation drafts,
                            String policyVersion, Map<UUID, Set<String>> protectedFields, List<Grant> grants) {
        this(identity, failures, drafts, policyVersion, protectedFields, grants, List.of());
    }

    public PimDraftCommands(PimJwtIdentity identity, PimCommandFailures failures, AuditedDraftCreation drafts, String policyVersion,
                            Map<UUID, Set<String>> protectedFields, List<Grant> grants, List<EditGrant> edits) {
        Assert.hasText(policyVersion, "Draft grant policy version is required");
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.drafts = drafts;
        this.policyVersion = policyVersion;
        this.protectedFields = protectedFields.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        this.grants = List.copyOf(grants);
        this.edits = List.copyOf(edits);
    }

    public Decision create(JwtAuthenticationToken authentication, CreateDraftProductCommand requested) {
        return failures.record(PimCommandFailures.Operation.DRAFT_CREATE, identity, authentication,
                () -> createChecked(authentication, requested));
    }

    private Decision createChecked(JwtAuthenticationToken authentication, CreateDraftProductCommand requested) {
        if (authentication == null || !authentication.isAuthenticated() || requested == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        var attributes = requested.attributes() == null
                ? Map.<String, AttributeValue>of()
                : Map.copyOf(requested.attributes());
        if (actor.type() != ActorType.HUMAN || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))
                || requested.vendorItemId() != null || !namedFields(attributes.keySet())
                || grants.stream().noneMatch(grant -> grant.actor().equals(actor)
                        && grant.categoryId().equals(requested.categoryId())
                        && allowsDirectFields(grant.categoryId(), attributes.keySet())
                        && grant.draftAttributes().containsAll(attributes.keySet()))) {
            throw denied();
        }
        var command = new CreateDraftProductCommand(requested.code(), requested.name(), requested.description(),
                requested.categoryId(), attributes, null);
        return drafts.create(command, actor.issuer(), actor.subject(), policyVersion);
    }

    public EditDecision edit(JwtAuthenticationToken authentication, UUID familyId, long expectedVersion,
                             Map<String, AttributeValue> requested) {
        return failures.record(PimCommandFailures.Operation.DRAFT_EDIT, identity, authentication,
                () -> editChecked(authentication, familyId, expectedVersion, requested));
    }

    private EditDecision editChecked(JwtAuthenticationToken authentication, UUID familyId, long expectedVersion,
                             Map<String, AttributeValue> requested) {
        if (authentication == null || !authentication.isAuthenticated() || familyId == null) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        if (actor.type() != ActorType.HUMAN || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        var fields = requested == null ? Map.<String, AttributeValue>of() : Map.copyOf(requested);
        if (fields.isEmpty() || !namedFields(fields.keySet())) {
            throw denied();
        }
        var categories = edits.stream()
                .filter(grant -> grant.familyId().equals(familyId) && grant.actor().equals(actor)
                        && grant.draftAttributes().containsAll(fields.keySet())
                        && allowsDirectFields(grant.categoryId(), fields.keySet()))
                .map(EditGrant::categoryId).collect(Collectors.toUnmodifiableSet());
        if (categories.isEmpty()) {
            throw denied();
        }
        try {
            return drafts.edit(familyId, categories, expectedVersion, fields, actor.issuer(), actor.subject(), policyVersion);
        } catch (DraftTargetUnavailable rejected) {
            throw denied();
        }
    }

    private boolean allowsDirectFields(UUID categoryId, Set<String> requested) {
        Set<String> protectedForCategory = protectedFields.get(categoryId);
        return protectedForCategory != null && java.util.Collections.disjoint(protectedForCategory, requested);
    }

    private static boolean namedFields(Set<String> fields) {
        return fields.stream().allMatch(key -> !key.isBlank() && key.equals(key.strip()) && key.equals(key.trim()));
    }

    private AccessDeniedException denied() {
        LOG.info("PIM manual draft command denied by policy {}", policyVersion);
        return new AccessDeniedException("Draft command is not permitted");
    }
}
