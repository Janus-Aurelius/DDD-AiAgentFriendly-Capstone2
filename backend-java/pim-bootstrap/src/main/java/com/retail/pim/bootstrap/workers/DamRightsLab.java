package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Period;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Revision;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Scope;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Suitability;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Terms;
import com.retail.pim.dam.infrastructure.persistence.ReviewedAssetStore;
import com.retail.pim.shared.exceptions.DomainException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit synthetic assembly. DAM decisions describe rights only, without granting retrieval or distribution. */
public final class DamRightsLab {
    public record Grant(Actor reviewer, Actor scanner, Set<Actor> readers, Set<UUID> evidence, Scope campaignScope) {
        public Grant {
            readers = Set.copyOf(readers);
            evidence = Set.copyOf(evidence);
        }
    }

    public record Assessment(Revision revision, Suitability result, boolean overlapsCampaign,
                             boolean rightsInForceAtAssessment, OffsetDateTime assessedAt) {}

    private final PimJwtIdentity identity;
    private final ReviewedAssetStore store;
    private final TransactionTemplate transactions;
    private final Map<UUID, Grant> grants;
    private final Clock clock;

    public DamRightsLab(PimJwtIdentity identity, ReviewedAssetStore store, PlatformTransactionManager manager,
                        Map<UUID, Grant> grants, Clock clock) {
        this.identity = identity;
        this.store = store;
        this.grants = Map.copyOf(grants);
        this.clock = clock;
        transactions = new TransactionTemplate(manager);
        transactions.setTimeout(3);
    }

    public Revision recordReview(JwtAuthenticationToken token, UUID asset, long expected, Terms terms) {
        var actor = actor(token);
        var grant = grant(asset);
        if (actor.type() != ActorType.HUMAN || !actor.equals(grant.reviewer()) || terms == null
                || (terms.evidence() != null && !grant.evidence().contains(terms.evidence()))) {
            throw denied();
        }
        return transactions.execute(status -> {
            store.lock(asset, expected == 0).orElseThrow(() -> new DomainException("DAM asset unavailable"));
            long current = store.latest(asset).map(Revision::version).orElse(0L);
            if (current != expected) {
                throw new DomainException("DAM revision conflict");
            }
            store.append(asset, current + 1, terms, actor.issuer(), actor.subject());
            return store.latest(asset).orElseThrow();
        });
    }

    public Assessment assess(JwtAuthenticationToken token, UUID asset, Scope requested, Period campaign) {
        var grant = requireReader(token, asset);
        if (campaign == null || !grant.campaignScope().equals(requested)) {
            throw denied();
        }
        var revision = store.latest(asset).orElseThrow(() -> new DomainException("DAM asset unavailable"));
        var now = OffsetDateTime.now(clock);
        return new Assessment(revision, revision.terms().assess(requested, campaign),
                revision.terms().overlaps(requested, campaign), revision.terms().coversInstant(requested, now), now);
    }

    public List<Revision> history(JwtAuthenticationToken token, UUID asset) {
        var actor = actor(token);
        if (!actor.equals(grant(asset).reviewer())) {
            throw denied();
        }
        return store.history(asset);
    }

    public boolean scan(JwtAuthenticationToken token, UUID asset) {
        var actor = actor(token);
        if (actor.type() != ActorType.MACHINE || !actor.equals(grant(asset).scanner())) {
            throw denied();
        }
        return Boolean.TRUE.equals(transactions.execute(status -> {
            if (store.lock(asset, false).isEmpty()) {
                return false;
            }
            var current = store.latest(asset).orElseThrow();
            var notice = current.terms().noticeAt(OffsetDateTime.now(clock), Duration.ofHours(24));
            return notice != null && store.stageNotice(current, notice);
        }));
    }

    private Grant requireReader(JwtAuthenticationToken token, UUID asset) {
        var actor = actor(token);
        var grant = grant(asset);
        if (!grant.readers().contains(actor)) {
            throw denied();
        }
        return grant;
    }

    private Grant grant(UUID asset) {
        var grant = asset == null ? null : grants.get(asset);
        if (grant == null) {
            throw denied();
        }
        return grant;
    }

    private Actor actor(JwtAuthenticationToken token) {
        if (token == null || !token.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(token.getToken());
        if (actor.type() == null || actor.subject() == null || actor.subject().isBlank()
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return actor;
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("DAM operation is not permitted");
    }
}
