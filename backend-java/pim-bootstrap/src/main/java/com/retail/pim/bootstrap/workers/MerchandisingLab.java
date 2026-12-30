package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Key;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.Revision;
import com.retail.pim.catalog.domain.model.MerchandisingRelationship.State;
import com.retail.pim.catalog.infrastructure.persistence.PostgresMerchandisingRelationships;
import com.retail.pim.shared.exceptions.DomainException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicitly assembled synthetic command and read boundary. This class has no HTTP or tool binding. */
public final class MerchandisingLab {
    public record Grant(Target source, Target target, Set<Actor> authors, Set<Actor> stewards,
                        Set<Actor> readers, Set<UUID> evidence) {
        public Grant {
            authors = Set.copyOf(authors);
            stewards = Set.copyOf(stewards);
            readers = Set.copyOf(readers);
            evidence = Set.copyOf(evidence);
        }
    }

    public record PublishedLink(Key key, long version) {}

    private final PimJwtIdentity identity;
    private final PostgresMerchandisingRelationships store;
    private final RecoverySkuAvailability eligibility;
    private final NamedParameterJdbcOperations jdbc;
    private final Map<Key, Grant> grants;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;

    public MerchandisingLab(PimJwtIdentity identity, PostgresMerchandisingRelationships store,
                            RecoverySkuAvailability eligibility, NamedParameterJdbcOperations jdbc,
                            PlatformTransactionManager manager, Map<Key, Grant> grants) {
        this.identity = identity;
        this.store = store;
        this.eligibility = eligibility;
        this.jdbc = jdbc;
        this.grants = Map.copyOf(grants);
        this.writes = new TransactionTemplate(manager);
        this.reads = new TransactionTemplate(manager);
        reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reads.setTimeout(2);
    }

    public long draft(JwtAuthenticationToken token, Key key, long expected, UUID evidence, String rationale) {
        var actor = actor(token);
        var grant = grant(key);
        if (!grant.authors().contains(actor) || evidence == null || !grant.evidence().contains(evidence)) {
            throw denied();
        }
        if (rationale == null || rationale.isBlank() || rationale.length() > 500) {
            throw new DomainException("A bounded relationship rationale is required");
        }
        return writes.execute(status -> {
            if (!validEndpoints(grant)) {
                throw new DomainException("Relationship endpoints unavailable");
            }
            UUID id = store.lockOrCreate(key, expected == 0);
            expectVersion(store.latest(id), expected);
            store.append(id, expected + 1, State.DRAFT, evidence, rationale.strip(), actor.issuer(), actor.subject());
            return expected + 1;
        });
    }

    public long review(JwtAuthenticationToken token, Key key, long expected) {
        return decide(token, key, expected, State.APPROVED);
    }

    public long withdraw(JwtAuthenticationToken token, Key key, long expected) {
        return decide(token, key, expected, State.WITHDRAWN);
    }

    private long decide(JwtAuthenticationToken token, Key key, long expected, State next) {
        var actor = actor(token);
        var grant = grant(key);
        if (!grant.stewards().contains(actor)) {
            throw denied();
        }
        return writes.execute(status -> {
            UUID id = store.lockOrCreate(key, false);
            var current = store.latest(id);
            expectVersion(current, expected);
            var revision = current.orElseThrow(() -> new DomainException("Relationship unavailable"));
            if (next == State.APPROVED && (revision.state() != State.DRAFT
                    || (revision.issuer().equals(actor.issuer()) && revision.subject().equals(actor.subject()))
                    || !grant.evidence().contains(revision.evidenceId()) || !validEndpoints(grant))) {
                throw new DomainException("Relationship cannot be approved");
            }
            if (next == State.WITHDRAWN) {
                revision = store.published(key)
                        .orElseThrow(() -> new DomainException("No published relationship to withdraw"));
            }
            store.append(id, expected + 1, next, revision.evidenceId(), revision.rationale(), actor.issuer(), actor.subject());
            return expected + 1;
        });
    }

    public List<Revision> history(JwtAuthenticationToken token, Key key) {
        var actor = actor(token);
        var grant = grant(key);
        if (!grant.authors().contains(actor) && !grant.stewards().contains(actor)) {
            throw denied();
        }
        return store.history(key);
    }

    public Optional<PublishedLink> current(JwtAuthenticationToken token, Key key) {
        var actor = actor(token);
        var grant = grant(key);
        if (!grant.readers().contains(actor)) {
            throw denied();
        }
        try {
            return reads.execute(status -> store.published(key).filter(revision -> eligible(grant))
                    .map(revision -> new PublishedLink(key, revision.version())));
        } catch (DataAccessException | TransactionException | DomainException | IllegalArgumentException unavailable) {
            return Optional.empty();
        }
    }

    private boolean eligible(Grant grant) {
        var families = List.of(grant.source().familyId(), grant.target().familyId()).stream().distinct().toList();
        if (jdbc.queryForList("""
                SELECT id FROM catalog.product_family WHERE id IN (:families) ORDER BY id FOR UPDATE
                """, Map.of("families", families), UUID.class).size() != families.size()) {
            return false;
        }
        return eligibility.isEligible(grant.source(), "VN", "ONLINE", false)
                && eligibility.isEligible(grant.target(), "VN", "ONLINE", false);
    }

    private boolean validEndpoints(Grant grant) {
        return exists(grant.source()) && exists(grant.target());
    }

    private boolean exists(Target target) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM catalog.product_variant WHERE id = :sku AND product_family_id = :family)
                """, Map.of("sku", target.skuId(), "family", target.familyId()), Boolean.class));
    }

    private Grant grant(Key key) {
        if (key == null || key.source() == null || key.target() == null || key.source().equals(key.target())) {
            throw new DomainException("Distinct relationship endpoints are required");
        }
        var grant = grants.get(key);
        if (grant == null || !key.source().equals(grant.source().skuId()) || !key.target().equals(grant.target().skuId())) {
            throw denied();
        }
        return grant;
    }

    private Actor actor(JwtAuthenticationToken token) {
        if (token == null || !token.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(token.getToken());
        if (actor.type() != ActorType.HUMAN || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return actor;
    }

    private static void expectVersion(Optional<Revision> revision, long expected) {
        if (revision.map(Revision::version).orElse(0L) != expected) {
            throw new DomainException("Relationship version conflict");
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Merchandising operation is not permitted");
    }
}
