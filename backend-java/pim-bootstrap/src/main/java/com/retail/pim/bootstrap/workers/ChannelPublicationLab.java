package com.retail.pim.bootstrap.workers;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Attempt;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Evidence;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Feedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Result;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Status;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicitly assembled synthetic adapter. Its outcome conveys external acknowledgement only. */
public final class ChannelPublicationLab {
    public record Destination(String mappingVersion, String listingLocale, Set<Target> scope, Set<Actor> submitters,
                              Set<Actor> reporters, Set<Actor> readers, Set<UUID> evidence,
                              Set<String> reasonCodes) {
        public Destination {
            scope = Set.copyOf(scope);
            submitters = Set.copyOf(submitters);
            reporters = Set.copyOf(reporters);
            readers = Set.copyOf(readers);
            evidence = Set.copyOf(evidence);
            reasonCodes = Set.copyOf(reasonCodes);
        }
    }

    private final PimJwtIdentity identity;
    private final CatalogReleaseHistory releases;
    private final CatalogRecoveryJournal journal;
    private final RecoverySkuAvailability eligibility;
    private final PostgresPublicationFeedback store;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final TransactionTemplate writes;
    private final Map<String, Destination> destinations;

    public ChannelPublicationLab(PimJwtIdentity identity, CatalogReleaseHistory releases,
                                 CatalogRecoveryJournal journal,
                                 RecoverySkuAvailability eligibility, PostgresPublicationFeedback store,
                                 ObjectMapper json, PlatformTransactionManager manager,
                                 Map<String, Destination> destinations) {
        this.identity = identity;
        this.releases = releases;
        this.journal = journal;
        this.eligibility = eligibility;
        this.store = store;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setTimeout(3);
        this.writes = new TransactionTemplate(manager);
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writes.setTimeout(3);
        this.destinations = Map.copyOf(destinations);
    }

    public Attempt submit(JwtAuthenticationToken token, String destination, Target target, UUID releaseId,
                          long releaseVersion, UUID requestId) {
        var actor = actor(token);
        var config = destination(destination);
        if (target == null || !config.submitters().contains(actor) || !config.scope().contains(target)) {
            throw denied();
        }
        if (requestId == null || releaseId == null || releaseVersion < 1) {
            throw new DomainException("Exact release and request identity are required");
        }
        return writes.execute(status -> {
            lockDestination(destination, config);
            var existing = store.attempt(destination, requestId);
            if (existing.isPresent()) {
                var attempt = existing.get();
                if (!target.familyId().equals(attempt.family()) || !target.skuId().equals(attempt.sku())
                        || !releaseId.equals(attempt.releaseId()) || releaseVersion != attempt.releaseVersion()) {
                    throw new DomainException("Publication request identity already used");
                }
                return attempt;
            }
            if (!eligibility.isEligible(target, "VN", "ONLINE", false)) {
                throw new DomainException("Release is not eligible for this publication attempt");
            }
            var release = releases.current(target.familyId(), "VN", "ONLINE")
                    .filter(value -> value.id().equals(releaseId) && value.version() == releaseVersion)
                    .orElseThrow(() -> new DomainException("Publication release does not match current authority"));
            UUID eventId = journal.capture(target.familyId()).entries().stream()
                    .filter(entry -> matchesRelease(entry.envelope(), releaseId, releaseVersion))
                    .map(CatalogRecoveryJournal.Entry::id).findFirst()
                    .orElseThrow(() -> new DomainException("Committed release fact unavailable"));
            var attempt = new Attempt(destination, requestId, target.familyId(), target.skuId(), release.id(),
                    release.version(), eventId, release.market(), release.channel(), config.mappingVersion(), config.listingLocale());
            if (!attempt.equals(store.record(attempt, actor.issuer(), actor.subject()))) {
                throw new DomainException("Publication request identity already used");
            }
            return attempt;
        });
    }

    public Result receive(JwtAuthenticationToken token, String destination, Feedback feedback) {
        var actor = actor(token);
        var config = destination(destination);
        if (!config.reporters().contains(actor)) {
            throw denied();
        }
        if (feedback == null || feedback.messageId() == null || feedback.requestId() == null
                || feedback.outcome() == null || feedback.occurredAt() == null || feedback.reasonCode() == null
                || feedback.evidenceId() == null || !config.reasonCodes().contains(feedback.reasonCode())
                || !config.evidence().contains(feedback.evidenceId())) {
            throw new DomainException("Invalid synthetic publication feedback");
        }
        return writes.execute(status -> {
            lockDestination(destination, config);
            return store.receive(destination, feedback, actor.issuer(), actor.subject());
        });
    }

    public Optional<Evidence> history(JwtAuthenticationToken token, String destination, UUID request) {
        var config = reader(token, destination);
        return transaction.execute(status -> store.evidence(destination, request)
                .filter(value -> config.scope().contains(new Target(value.attempt().family(), value.attempt().sku()))));
    }

    public Optional<Status> current(JwtAuthenticationToken token, String destination, Target target) {
        var config = reader(token, destination);
        if (target == null || !config.scope().contains(target)) {
            throw denied();
        }
        try {
            return transaction.execute(status -> {
                if (!eligibility.isEligible(target, "VN", "ONLINE", false)) {
                    return Optional.empty();
                }
                var release = releases.current(target.familyId(), "VN", "ONLINE").orElseThrow();
                return store.latest(destination, target.skuId()).flatMap(request -> store.evidence(destination, request))
                        .filter(value -> release.id().equals(value.attempt().releaseId())
                                && release.version() == value.attempt().releaseVersion()
                                && config.mappingVersion().equals(value.attempt().mappingVersion())
                                && config.listingLocale().equals(value.attempt().listingLocale()))
                        .map(Evidence::status);
            });
        } catch (DataAccessException | TransactionException | DomainException | IllegalArgumentException unavailable) {
            return Optional.empty();
        }
    }

    private void lockDestination(String destination, Destination config) {
        if (!store.lockDestination(destination, config.mappingVersion(), config.listingLocale())) {
            throw new DomainException("Destination mapping configuration does not match");
        }
    }

    private boolean matchesRelease(String envelope, UUID releaseId, long version) {
        try {
            var fact = json.readTree(envelope);
            return "ReleasePublished".equals(fact.path("type").asText())
                    && releaseId.toString().equals(fact.path("data").path("releaseId").asText())
                    && version == fact.path("data").path("releaseVersion").asLong();
        } catch (JsonProcessingException unreadable) {
            throw new DomainException("Committed release fact unavailable");
        }
    }

    private Destination reader(JwtAuthenticationToken token, String destination) {
        var actor = actor(token);
        var config = destination(destination);
        if (!config.readers().contains(actor)) {
            throw denied();
        }
        return config;
    }

    private Destination destination(String name) {
        var config = name == null ? null : destinations.get(name);
        if (config == null) {
            throw denied();
        }
        return config;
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
        return new AccessDeniedException("Publication operation is not permitted");
    }
}
