package com.retail.pim.bootstrap.workers;

import com.fasterxml.jackson.databind.JsonNode;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.Pin;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.Revision;
import com.retail.pim.localization.infrastructure.persistence.ReviewedLocaleStore.State;
import com.retail.pim.shared.exceptions.DomainException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicitly assembled vi-VN v1 fixture. No legacy relay, storefront, or agent registration. */
public final class ReviewedLocalizationLab {
    public record Measurement(BigDecimal value, String unit) {}
    public record Representation(Pin pin, long version, String description, Measurement length) {}
    public record Grants(Actor author, Actor reviewer, Actor publisher, Actor consumer, Set<UUID> evidence) {
        public Grants {
            evidence = Set.copyOf(evidence);
        }
    }

    private final PimJwtIdentity identity;
    private final CatalogReleaseHistory releases;
    private final RecoverySkuAvailability eligibility;
    private final ReviewedLocaleStore store;
    private final TransactionTemplate transactions;
    private final Pin pin;
    private final Grants grants;

    public ReviewedLocalizationLab(PimJwtIdentity identity, CatalogReleaseHistory releases,
                                   RecoverySkuAvailability eligibility, ReviewedLocaleStore store,
                                   PlatformTransactionManager manager, Pin pin, Grants grants) {
        if (!"vi-VN".equals(pin.locale()) || pin.ruleVersion() != 1
                || !"VN".equals(pin.market()) || !"ONLINE".equals(pin.channel())) {
            throw new IllegalArgumentException("Unsupported synthetic localization rule");
        }
        this.identity = identity;
        this.releases = releases;
        this.eligibility = eligibility;
        this.store = store;
        this.transactions = new TransactionTemplate(manager);
        transactions.setTimeout(3);
        this.pin = pin;
        this.grants = grants;
    }

    public long draft(JwtAuthenticationToken token, long expected, String description, Measurement length, UUID evidence) {
        var author = authorize(token, grants.author(), ActorType.HUMAN);
        if (description == null || description.isBlank() || description.length() > 500 || evidence == null
                || !grants.evidence().contains(evidence)) {
            throw new DomainException("Reviewed translation evidence and bounded description are required");
        }
        return transactions.execute(status -> {
            var base = releases.find(pin.family(), pin.releaseVersion()).filter(this::matches)
                    .orElseThrow(() -> new DomainException("Pinned Catalog release unavailable"));
            JsonNode dimensions = null;
            for (var member : base.payload().path("members")) {
                if (pin.sku().toString().equals(member.path("id").asText())) {
                    dimensions = member.path("dimensions");
                    break;
                }
            }
            if (dimensions == null || !dimensions.path("length").isNumber()
                    || dimensions.path("length").decimalValue().signum() <= 0 || !"cm".equals(dimensions.path("unit").asText())
                    || length == null || length.value() == null || !"mm".equals(length.unit())
                    || length.value().compareTo(dimensions.path("length").decimalValue().movePointRight(1)) != 0) {
                throw new DomainException("Display length must be equivalent to the pinned Catalog dimension");
            }
            lock(expected, expected == 0);
            store.append(pin.item(), expected + 1, State.DRAFT, description.strip(),
                    length.value(), evidence, author.issuer(), author.subject());
            return expected + 1;
        });
    }

    public long review(JwtAuthenticationToken token, long expected) {
        var reviewer = authorize(token, grants.reviewer(), ActorType.HUMAN);
        return transactions.execute(status -> {
            var revision = lock(expected, false);
            if (revision.state() != State.DRAFT || (revision.issuer().equals(reviewer.issuer())
                    && revision.subject().equals(reviewer.subject())) || !grants.evidence().contains(revision.evidence())) {
                throw new DomainException("Independent review of the current draft is required");
            }
            append(revision, State.REVIEWED, reviewer);
            return expected + 1;
        });
    }

    public UUID publish(JwtAuthenticationToken token, long expected) {
        var publisher = authorize(token, grants.publisher(), ActorType.HUMAN);
        return transactions.execute(status -> {
            var revision = lock(expected, false);
            if (revision.state() != State.REVIEWED || !currentlyPermitted()) {
                throw new DomainException("Regional publication requires reviewed content and current base authority");
            }
            append(revision, State.PUBLISHED, publisher);
            return store.stage(pin.item(), expected + 1);
        });
    }

    public boolean consume(JwtAuthenticationToken token, UUID event) {
        var consumer = authorize(token, grants.consumer(), ActorType.MACHINE);
        return Boolean.TRUE.equals(transactions.execute(status -> pin.equals(store.lock(pin, false)) && currentlyPermitted()
                && store.deliver(pin.item(), event, consumerId(consumer))));
    }

    public Optional<Representation> read(JwtAuthenticationToken token) {
        var consumer = authorize(token, grants.consumer(), ActorType.MACHINE);
        return transactions.execute(status -> pin.equals(store.lock(pin, false)) && currentlyPermitted()
                ? store.delivered(pin.item(), consumerId(consumer))
                        .map(revision -> new Representation(pin, revision.version(), revision.description(),
                                new Measurement(revision.lengthMm(), "mm")))
                : Optional.empty());
    }

    private static String consumerId(Actor consumer) {
        return consumer.issuer() + "/" + consumer.subject();
    }

    public List<Revision> history(JwtAuthenticationToken token) {
        authorize(token, grants.reviewer(), ActorType.HUMAN);
        return transactions.execute(status -> pin.equals(store.lock(pin, false)) ? store.history(pin.item()) : List.of());
    }

    private boolean currentlyPermitted() {
        return eligibility.isEligible(new Target(pin.family(), pin.sku()), pin.market(), pin.channel(), false)
                && releases.current(pin.family(), pin.market(), pin.channel()).filter(this::matches).isPresent();
    }

    private boolean matches(CatalogReleaseHistory.Release release) {
        return release.id().equals(pin.release()) && release.version() == pin.releaseVersion()
                && release.market().equals(pin.market()) && release.channel().equals(pin.channel());
    }

    private Revision lock(long expected, boolean create) {
        if (!pin.equals(store.lock(pin, create))) {
            throw new DomainException("Regional item pin unavailable");
        }
        var revision = store.latest(pin.item());
        if (revision.map(Revision::version).orElse(0L) != expected) {
            throw new DomainException("Regional revision conflict");
        }
        return revision.orElse(null);
    }

    private void append(Revision revision, State next, Actor actor) {
        store.append(pin.item(), revision.version() + 1, next, revision.description(), revision.lengthMm(),
                revision.evidence(), actor.issuer(), actor.subject());
    }

    private Actor authorize(JwtAuthenticationToken token, Actor grant, ActorType type) {
        if (token == null || !token.isAuthenticated()) {
            throw new AccessDeniedException("Localization operation is not permitted");
        }
        var actor = identity.actor(token.getToken());
        if (!grant.equals(actor) || actor.type() != type
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw new AccessDeniedException("Localization operation is not permitted");
        }
        return actor;
    }
}
