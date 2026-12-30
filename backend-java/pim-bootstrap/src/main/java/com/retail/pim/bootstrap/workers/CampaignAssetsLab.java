package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.bootstrap.workers.DamRightsLab.Assessment;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Pin;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Reference;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Revision;
import com.retail.pim.catalog.infrastructure.persistence.CampaignAssetStore.Role;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Period;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Scope;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Synthetic release-bound campaign assembly; it exposes no public or agent route. */
public final class CampaignAssetsLab {
    public enum Distribution { ALLOWED, RIGHTS_UNAVAILABLE, RIGHTS_REVISION_CHANGED, CANDIDATE_ONLY, PRODUCT_WITHHELD }
    public record AssetResult(Reference reference, Assessment suitability, Distribution distribution) {}
    public record Campaign(Pin pin, long approvedVersion, boolean currentProductReady,
                           boolean primarySatisfied, Optional<ReviewedLocalizationLab.Representation> regional,
                           List<AssetResult> assets) {
        public Campaign {
            assets = List.copyOf(assets);
        }

        public boolean publicationReady() {
            return currentProductReady && primarySatisfied;
        }
    }
    public record Grants(Actor author, Actor reviewer, Actor reader, Map<UUID, Role> assets) {
        public Grants {
            assets = Map.copyOf(assets);
        }
    }

    private final PimJwtIdentity identity;
    private final CampaignAssetStore store;
    private final DamRightsLab dam;
    private final ReviewedLocalizationLab localization;
    private final CommercialReadinessLab readiness;
    private final JwtAuthenticationToken rightsReader;
    private final JwtAuthenticationToken localeReader;
    private final JwtAuthenticationToken readinessReader;
    private final TransactionTemplate transactions;
    private final Pin pin;
    private final Key commercialKey;
    private final Grants grants;

    public CampaignAssetsLab(PimJwtIdentity identity, CampaignAssetStore store, DamRightsLab dam,
                             ReviewedLocalizationLab localization, CommercialReadinessLab readiness,
                             JwtAuthenticationToken rightsReader, JwtAuthenticationToken localeReader,
                             JwtAuthenticationToken readinessReader, PlatformTransactionManager manager,
                             Pin pin, Key commercialKey, Grants grants) {
        if (!pin.destination().equals(commercialKey.destination())
                || !readiness.targetFor(commercialKey).equals(new RecoverySkuAvailability.Target(pin.family(), pin.sku()))) {
            throw new IllegalArgumentException("Commercial identity must match the pinned asset scope");
        }
        this.identity = identity;
        this.store = store;
        this.dam = dam;
        this.localization = localization;
        this.readiness = readiness;
        this.rightsReader = rightsReader;
        this.localeReader = localeReader;
        this.readinessReader = readinessReader;
        this.transactions = new TransactionTemplate(manager);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transactions.setTimeout(5);
        this.pin = pin;
        this.commercialKey = commercialKey;
        this.grants = grants;
    }

    public long associate(JwtAuthenticationToken token, long expected, Map<UUID, Role> candidates) {
        var actor = authorize(token, grants.author());
        if (candidates.isEmpty() || !grants.assets().entrySet().containsAll(candidates.entrySet())) {
            throw new AccessDeniedException("Asset association scope is not granted");
        }
        return transactions.execute(status -> {
            lock(expected, expected == 0);
            var references = new ArrayList<Reference>();
            candidates.forEach((asset, role) -> {
                var opinion = assess(asset);
                references.add(new Reference(asset, opinion.revision().version(), opinion.revision().licence(),
                        opinion.revision().terms().evidence(), role, false));
            });
            store.append(pin.id(), expected + 1, false, actor.issuer(), actor.subject(), references);
            return expected + 1;
        });
    }

    public long approve(JwtAuthenticationToken token, long expected) {
        var actor = authorize(token, grants.reviewer());
        return transactions.execute(status -> {
            var current = lock(expected, false);
            if ((actor.issuer().equals(current.issuer()) && actor.subject().equals(current.subject()))
                    || !productReady(currentRegional())) {
                throw new DomainException("Independent review and current pinned product authority are required");
            }
            var reviewed = new ArrayList<Reference>();
            for (var candidate : store.references(pin.id(), expected)) {
                var opinion = assess(candidate.asset());
                if (!sameRevision(candidate, opinion)) {
                    throw new DomainException("Asset rights changed during review");
                }
                reviewed.add(new Reference(candidate.asset(), candidate.assetVersion(), candidate.licence(),
                        candidate.evidence(), candidate.role(), opinion.overlapsCampaign()));
            }
            if (reviewed.stream().noneMatch(value -> value.role() == Role.PRIMARY && value.approved())) {
                throw new DomainException("A reviewed primary image with applicable campaign rights is required");
            }
            store.append(pin.id(), expected + 1, true, actor.issuer(), actor.subject(), reviewed);
            return expected + 1;
        });
    }

    public Campaign current(JwtAuthenticationToken token) {
        authorize(token, grants.reader());
        return transactions.execute(status -> {
            verifyPin(false);
            var approved = store.latest(pin.id()).filter(Revision::approved)
                    .orElseThrow(() -> new DomainException("Approved campaign asset set unavailable"));
            var regional = currentRegional();
            boolean productReady = productReady(regional);
            var results = store.references(pin.id(), approved.version()).stream()
                    .map(reference -> evaluate(reference, productReady)).toList();
            boolean primary = results.stream().anyMatch(result -> result.reference().role() == Role.PRIMARY
                    && result.distribution() == Distribution.ALLOWED);
            return new Campaign(pin, approved.version(), productReady, primary, regional, results);
        });
    }

    public List<Reference> historical(JwtAuthenticationToken token, long version) {
        authorize(token, grants.reviewer());
        return transactions.execute(status -> {
            verifyPin(false);
            return store.references(pin.id(), version);
        });
    }

    private AssetResult evaluate(Reference reference, boolean productReady) {
        var opinion = assess(reference.asset());
        Distribution result;
        if (!reference.approved()) {
            result = Distribution.CANDIDATE_ONLY;
        } else if (!sameRevision(reference, opinion)) {
            result = Distribution.RIGHTS_REVISION_CHANGED;
        } else if (!opinion.rightsInForceAtAssessment()) {
            result = Distribution.RIGHTS_UNAVAILABLE;
        } else {
            result = productReady ? Distribution.ALLOWED : Distribution.PRODUCT_WITHHELD;
        }
        return new AssetResult(reference, opinion, result);
    }

    private Optional<ReviewedLocalizationLab.Representation> currentRegional() {
        return localization.read(localeReader).filter(value -> value.pin().item().equals(pin.regionalItem())
                && value.version() == pin.regionalVersion() && value.pin().release().equals(pin.release())
                && value.pin().releaseVersion() == pin.releaseVersion() && value.pin().family().equals(pin.family())
                && value.pin().sku().equals(pin.sku()) && value.pin().locale().equals(pin.locale())
                && value.pin().market().equals(pin.market()) && value.pin().channel().equals(pin.channel()));
    }

    private boolean productReady(Optional<ReviewedLocalizationLab.Representation> regional) {
        if (regional.isEmpty()) {
            return false;
        }
        var current = readiness.currentInTransaction(readinessReader, commercialKey);
        return current.publicationReady() && pin.release().equals(current.releaseId());
    }

    private Assessment assess(UUID asset) {
        return dam.assess(rightsReader, asset, new Scope(pin.purpose(), pin.market(), pin.channel(), pin.destination()),
                new Period(pin.start(), pin.end()));
    }

    private static boolean sameRevision(Reference reference, Assessment opinion) {
        return reference.assetVersion() == opinion.revision().version()
                && reference.licence().equals(opinion.revision().licence());
    }

    private Revision lock(long expected, boolean create) {
        verifyPin(create);
        var revision = store.latest(pin.id());
        if (revision.filter(Revision::approved).isPresent() || revision.map(Revision::version).orElse(0L) != expected) {
            throw new DomainException("Campaign composition is approved or version is stale");
        }
        return revision.orElse(null);
    }

    private void verifyPin(boolean create) {
        if (store.lock(pin, create).filter(pin::equals).isEmpty()) {
            throw new DomainException("Pinned campaign composition unavailable");
        }
    }

    private Actor authorize(JwtAuthenticationToken token, Actor grant) {
        if (token == null || !token.isAuthenticated()) {
            throw new AccessDeniedException("Campaign operation is not permitted");
        }
        var actor = identity.actor(token.getToken());
        if (!actor.equals(grant) || actor.type() != ActorType.HUMAN
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw new AccessDeniedException("Campaign operation is not permitted");
        }
        return actor;
    }
}
