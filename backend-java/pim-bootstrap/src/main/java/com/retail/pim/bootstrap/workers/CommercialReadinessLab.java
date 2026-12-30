package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Observation;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Receipt;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Snapshot;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/** Authorized lab adapter between external commercial authority and internal Channel readiness. */
public final class CommercialReadinessLab {
    public record Binding(Target target, String currency, Actor producer, Actor reader) {}
    public enum Reason { READY, CATALOG_UNAVAILABLE, MISSING, CONFLICT, INVALID, STALE, DATASTORE_UNAVAILABLE }
    public record Readiness(UUID evaluationId, UUID releaseId, Long sourceVersion, UUID listingRequestId,
                            Status acknowledgement, Reason reason, boolean purchaseCandidate) {
        public boolean publicationReady() {
            return reason == Reason.READY;
        }
    }

    private final PimJwtIdentity identity;
    private final CatalogReleaseHistory releases;
    private final RecoverySkuAvailability eligibility;
    private final PostgresCommercialReadiness observations;
    private final PostgresPublicationFeedback publication;
    private final TransactionTemplate reads;
    private final TransactionTemplate writes;
    private final Map<Key, Binding> bindings;
    private final Clock clock;
    private final Duration freshness;

    public CommercialReadinessLab(PimJwtIdentity identity, CatalogReleaseHistory releases,
                                 RecoverySkuAvailability eligibility, PostgresCommercialReadiness observations,
                                 PostgresPublicationFeedback publication, PlatformTransactionManager manager,
                                 Map<Key, Binding> bindings, Clock clock, Duration freshness) {
        this.identity = identity;
        this.releases = releases;
        this.eligibility = eligibility;
        this.observations = observations;
        this.publication = publication;
        this.bindings = Map.copyOf(bindings);
        this.clock = clock;
        this.freshness = freshness;
        reads = new TransactionTemplate(manager);
        reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reads.setTimeout(3);
        writes = new TransactionTemplate(manager);
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writes.setTimeout(3);
    }

    public Receipt receive(JwtAuthenticationToken token, Key key, Snapshot snapshot) {
        var actor = actor(token);
        if (!binding(key).producer().equals(actor)) {
            throw denied();
        }
        if (snapshot == null || snapshot.sourceAt() == null || snapshot.version() < 1
                || (snapshot.currency() != null && snapshot.currency().length() > 8)
                || (snapshot.price() != null && (snapshot.price().precision() > 18
                || snapshot.price().scale() < 0 || snapshot.price().scale() > 4))) {
            throw new DomainException("Invalid commercial observation envelope");
        }
        return writes.execute(status -> observations.receive(key, snapshot, actor.issuer(), actor.subject()));
    }

    public Readiness current(JwtAuthenticationToken token, Key key) {
        try {
            return reads.execute(status -> currentInTransaction(token, key));
        } catch (DataAccessException | TransactionException | DomainException | IllegalArgumentException unavailable) {
            return new Readiness(null, null, null, null, null, Reason.DATASTORE_UNAVAILABLE, false);
        }
    }

    Readiness currentInTransaction(JwtAuthenticationToken token, Key key) {
        var actor = actor(token);
        var binding = binding(key);
        if (!binding.reader().equals(actor)) {
            throw denied();
        }
        return evaluate(key, binding);
    }

    private Readiness evaluate(Key key, Binding binding) {
        var now = OffsetDateTime.now(clock);
        var target = binding.target();
        var observation = observations.latest(key).orElse(null);
        boolean eligible;
        try {
            eligible = eligibility.isEligible(target, "VN", "ONLINE", false);
        } catch (DomainException denied) {
            eligible = false;
        }
        var release = releases.current(target.familyId(), "VN", "ONLINE").orElse(null);
        var listing = release == null ? null : publication.latest(key.destination(), target.skuId())
                .flatMap(request -> publication.evidence(key.destination(), request))
                .filter(value -> value.attempt().releaseId().equals(release.id())
                        && value.attempt().releaseVersion() == release.version())
                .orElse(null);
        Reason reason = eligible ? commercialReason(observation, binding.currency(), now) : Reason.CATALOG_UNAVAILABLE;
        Status acknowledgement = listing == null ? null : listing.status();
        boolean purchase = reason == Reason.READY && acknowledgement == Status.ACCEPTED
                && observation.snapshot().ats() > 0;
        var result = new Readiness(UUID.randomUUID(), release == null ? null : release.id(),
                observation == null ? null : observation.snapshot().version(),
                listing == null ? null : listing.attempt().requestId(), acknowledgement, reason, purchase);
        observations.recordEvaluation(result.evaluationId(), key, target.skuId(), result.sourceVersion(),
                result.releaseId(), result.listingRequestId(), acknowledgement == null ? null : acknowledgement.name(),
                reason.name(), purchase, now);
        return result;
    }

    private Reason commercialReason(Observation observation, String currency, OffsetDateTime now) {
        if (observation == null) {
            return Reason.MISSING;
        }
        if (observation.conflicting()) {
            return Reason.CONFLICT;
        }
        var facts = observation.snapshot();
        if (facts.price() == null || facts.price().signum() <= 0 || !currency.equals(facts.currency())
                || facts.ats() == null || facts.ats() < 0 || facts.sourceAt().isAfter(now)) {
            return Reason.INVALID;
        }
        return facts.sourceAt().plus(freshness).isAfter(now) ? Reason.READY : Reason.STALE;
    }

    Target targetFor(Key key) {
        return binding(key).target();
    }

    private Binding binding(Key key) {
        var binding = key == null ? null : bindings.get(key);
        if (binding == null) {
            throw denied();
        }
        return binding;
    }

    private Actor actor(JwtAuthenticationToken token) {
        if (token == null || !token.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(token.getToken());
        if (actor.type() != ActorType.MACHINE || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return actor;
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Commercial operation is not permitted");
    }
}
