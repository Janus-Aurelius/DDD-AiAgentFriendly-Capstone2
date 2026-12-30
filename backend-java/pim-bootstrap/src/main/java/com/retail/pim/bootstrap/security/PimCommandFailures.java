package com.retail.pim.bootstrap.security;

import com.retail.pim.shared.exceptions.DomainException;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Appends bounded failure facts independently of the command's transaction. */
@Component
public final class PimCommandFailures {
    private static final Logger LOG = LoggerFactory.getLogger(PimCommandFailures.class);

    public enum Operation {
        DRAFT_CREATE, DRAFT_EDIT, PROPOSAL_SUBMIT, PROPOSAL_REVIEW, RELEASE_PUBLISH,
        HOLD_PLACE, HOLD_CLEAR, SCHEMA_PUBLISH, SUPPLIER_STAGE, PROPOSAL_PROMOTE
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate journal;

    public PimCommandFailures(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        journal = new TransactionTemplate(manager);
        journal.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    <T> T record(Operation operation, PimJwtIdentity identity, JwtAuthenticationToken authentication,
                 Supplier<T> command) {
        try {
            return command.get();
        } catch (RuntimeException failure) {
            try {
                var actor = trustedActor(identity, authentication);
                journal.executeWithoutResult(status -> jdbc.update("""
                        INSERT INTO pim_security.command_failure
                            (id, operation, actor_issuer, actor_subject, actor_type, reason)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), operation.name(), actor == null ? null : actor.issuer(),
                        actor == null ? null : actor.subject(), actor == null ? null : actor.type().name(),
                        reason(failure)));
            } catch (RuntimeException auditUnavailable) {
                LOG.error("PIM command failure audit unavailable for {}", operation);
            }
            throw failure;
        }
    }

    private static PimJwtIdentity.Actor trustedActor(PimJwtIdentity identity, JwtAuthenticationToken authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        var actor = identity.actor(authentication.getToken());
        return actor.type() != null && actor.subject() != null && !actor.subject().isBlank()
                && actor.issuer().equals(authentication.getToken().getClaimAsString("iss")) ? actor : null;
    }

    private static String reason(RuntimeException failure) {
        if (failure instanceof AccessDeniedException) {
            return "DENIED";
        }
        if (failure instanceof DomainException || failure instanceof IllegalArgumentException
                || failure instanceof OptimisticLockingFailureException) {
            return "REJECTED";
        }
        return "UNAVAILABLE";
    }
}
