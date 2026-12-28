package com.retail.pim.bootstrap.security;

import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.EvidenceView;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Principal;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.ReadFailure;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.shared.exceptions.DomainException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionOperations;

/** Internal evidence projection for a separately granted reader in the isolated PIM lab. */
public final class PimProposalEvidence {
    private static final Logger LOG = LoggerFactory.getLogger(PimProposalEvidence.class);

    public record Request(UUID proposalId, Target target, UUID evidenceId) {}

    public record Grant(Actor reader, Request request) {}

    private final PimJwtIdentity identity;
    private final PostgresProposalSubmissions proposals;
    private final TransactionOperations transactions;
    private final Map<Grant, Set<String>> visibility;

    public PimProposalEvidence(PimJwtIdentity identity, PostgresProposalSubmissions proposals,
                              TransactionOperations transactions, Map<Grant, Set<String>> visibility) {
        this.identity = identity;
        this.proposals = proposals;
        this.transactions = transactions;
        this.visibility = visibility.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
    }

    public EvidenceView read(JwtAuthenticationToken authentication, Request request) {
        Actor actor = trustedActor(authentication);
        try {
            if (actor == null || actor.type() != ActorType.HUMAN || request == null || request.proposalId() == null
                    || request.target() == null || request.evidenceId() == null) {
                throw denied();
            }
            Set<String> fields = visibility.get(new Grant(actor, request));
            if (fields == null) {
                throw denied();
            }
            return transactions.execute(status -> proposals.evidence(request.proposalId(), request.target(),
                    request.evidenceId(), fields).orElseThrow(PimProposalEvidence::denied));
        } catch (AccessDeniedException denial) {
            audit(actor, ReadFailure.DENIED);
            throw denial;
        } catch (DataAccessException | TransactionException unavailable) {
            audit(actor, ReadFailure.UNAVAILABLE);
            throw new DomainException("Proposal evidence is unavailable");
        }
    }

    private Actor trustedActor(JwtAuthenticationToken authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Actor actor = identity.actor(authentication.getToken());
        if (actor.type() == null || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))) {
            return null;
        }
        return actor;
    }

    private void audit(Actor actor, ReadFailure reason) {
        try {
            var principal = actor == null ? null : new Principal(actor.issuer(), actor.subject(), actor.type().name());
            proposals.recordEvidenceReadFailure(principal, reason);
        } catch (DataAccessException | TransactionException unavailable) {
            LOG.error("Proposal evidence failure audit could not be recorded");
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Proposal evidence read is not permitted");
    }
}
