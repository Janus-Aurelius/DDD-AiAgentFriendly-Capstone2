package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.dam.application.services.CampaignPng;
import com.retail.pim.dam.application.services.PrivatePngObjects;
import com.retail.pim.dam.domain.model.ReviewedAssetRights.Suitability;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore.Binary;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore.Identity;
import com.retail.pim.dam.infrastructure.persistence.CampaignBinaryStore.Phase;
import com.retail.pim.shared.exceptions.DomainException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit lab assembly; the durable phase is recoverable independently of the object-store request. */
public final class CampaignBinaryLab {
    public enum Kind { ORIGINAL, THUMBNAIL }
    public record Metadata(UUID binaryId, String originalDigest, UUID renditionId, String specification,
                           String renditionDigest, Integer width, Integer height, Phase phase) {}
    public record Representation(Metadata metadata, Kind kind, byte[] png) {}

    private final PimJwtIdentity identity;
    private final Actor uploader;
    private final Actor processor;
    private final Set<Identity> scope;
    private final CampaignBinaryStore store;
    private final PrivatePngObjects objects;
    private final CampaignPng png = new CampaignPng();
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final CampaignAssetsLab campaign;

    public CampaignBinaryLab(PimJwtIdentity identity, Actor uploader, Actor processor, Set<Identity> scope,
                             CampaignBinaryStore store, PrivatePngObjects objects, PlatformTransactionManager manager,
                             Clock clock, CampaignAssetsLab campaign) {
        this.identity = identity;
        this.uploader = uploader;
        this.processor = processor;
        this.scope = Set.copyOf(scope);
        this.store = store;
        this.objects = objects;
        this.transactions = new TransactionTemplate(manager);
        transactions.setTimeout(3);
        this.clock = clock;
        this.campaign = campaign;
    }

    public Metadata upload(JwtAuthenticationToken token, Identity target, byte[] bytes) {
        authorize(token, target, uploader);
        requireOutsideTransaction();
        if (bytes == null || bytes.length > CampaignPng.MAX_BYTES) {
            throw new DomainException("PNG storage limit exceeded");
        }
        byte[] original = bytes.clone();
        png.decode(original);
        String digest = digest(original);
        var reserved = transactions.execute(status -> {
            store.reserve(target, digest, original.length, CampaignPng.SPECIFICATION, now(),
                    uploader.issuer(), uploader.subject());
            var stored = required(target);
            if (!stored.originalSha256().equals(digest) || stored.originalSize() != original.length
                    || !stored.specification().equals(CampaignPng.SPECIFICATION) || stored.phase() == Phase.ABANDONED) {
                throw new DomainException("Binary binding is immutable");
            }
            return stored;
        });
        if (reserved.phase() != Phase.RESERVED) {
            return metadata(reserved);
        }
        var claim = claim(reserved);
        try {
            objects.put(claim.originalKey(), original);
            verify(objects.get(claim.originalKey()), claim.originalSha256(), claim.originalSize());
            if (!Boolean.TRUE.equals(transactions.execute(status -> store.originalStored(claim, now())))) {
                throw new DomainException("Original storage claim expired");
            }
            return metadata(required(target));
        } finally {
            release(claim);
        }
    }

    public Metadata process(JwtAuthenticationToken token, Identity target) {
        authorize(token, target, processor);
        requireOutsideTransaction();
        var uploaded = required(target);
        if (uploaded.phase() == Phase.READY) {
            return metadata(uploaded);
        }
        if (uploaded.phase() != Phase.ORIGINAL_STORED
                || !uploaded.specification().equals(CampaignPng.SPECIFICATION)) {
            throw new DomainException("Original is not ready for this rendition specification");
        }
        var claim = claim(uploaded);
        try {
            byte[] original = objects.get(claim.originalKey());
            verify(original, claim.originalSha256(), claim.originalSize());
            var thumbnail = png.makeThumbnail(png.decode(original));
            String digest = digest(thumbnail.bytes());
            objects.put(claim.renditionKey(), thumbnail.bytes());
            verify(objects.get(claim.renditionKey()), digest, thumbnail.bytes().length);
            if (!Boolean.TRUE.equals(transactions.execute(status -> store.ready(claim, digest,
                    thumbnail.bytes().length, thumbnail.width(), thumbnail.height(), now())))) {
                throw new DomainException("Rendition claim expired");
            }
            return metadata(required(target));
        } finally {
            release(claim);
        }
    }

    /** Cleanup can only mark an incomplete reservation terminal; READY or retained originals are ineligible. */
    public boolean cleanIncomplete(JwtAuthenticationToken token, Identity target) {
        authorize(token, target, processor);
        requireOutsideTransaction();
        var abandoned = transactions.execute(status -> store.abandon(target, now()));
        if (abandoned.isEmpty()) {
            return false;
        }
        objects.delete(abandoned.get().originalKey());
        return true;
    }

    public Optional<Representation> retrieve(JwtAuthenticationToken token, UUID release, Identity target, Kind kind) {
        requireOutsideTransaction();
        if (kind == null || !permitted(token, release, target)) {
            return Optional.empty();
        }
        var candidate = store.find(target).filter(binary -> binary.phase() == Phase.READY);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        var binary = candidate.get();
        byte[] bytes;
        try {
            if (kind == Kind.ORIGINAL) {
                bytes = objects.get(binary.originalKey());
                verify(bytes, binary.originalSha256(), binary.originalSize());
            } else {
                bytes = objects.get(binary.renditionKey());
                verify(bytes, binary.renditionSha256(), binary.renditionSize());
            }
        } catch (IllegalStateException unavailable) {
            return Optional.empty();
        }
        return permitted(token, release, target) ? Optional.of(new Representation(metadata(binary), kind, bytes))
                : Optional.empty();
    }

    private boolean permitted(JwtAuthenticationToken token, UUID release, Identity target) {
        var current = campaign.current(token);
        if (target == null || !scope.contains(target)) {
            return false;
        }
        return current.pin().release().equals(release) && current.publicationReady() && current.assets().stream()
                .anyMatch(asset -> asset.reference().asset().equals(target.asset())
                        && asset.reference().assetVersion() == target.revision()
                        && asset.distribution() == CampaignAssetsLab.Distribution.ALLOWED
                        && asset.suitability().result() == Suitability.SUITABLE);
    }

    private Binary claim(Binary current) {
        return transactions.execute(status -> store.claim(current, now()))
                .orElseThrow(() -> new DomainException("Binary processing is busy or its retry budget is exhausted"));
    }

    private void release(Binary claim) {
        transactions.executeWithoutResult(status -> store.release(claim));
    }

    private Binary required(Identity target) {
        return store.find(target).orElseThrow(() -> new DomainException("Binary binding unavailable"));
    }

    private void authorize(JwtAuthenticationToken token, Identity target, Actor expected) {
        if (token == null || !token.isAuthenticated() || target == null || !scope.contains(target)) {
            throw denied();
        }
        var actor = identity.actor(token.getToken());
        if (!actor.equals(expected) || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Binary operation is not permitted");
    }

    private static void requireOutsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Object storage calls require a separate transaction boundary");
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static Metadata metadata(Binary value) {
        return new Metadata(value.id(), value.originalSha256(), value.renditionId(), value.specification(),
                value.renditionSha256(), value.width(), value.height(), value.phase());
    }

    private static void verify(byte[] bytes, String expected, int length) {
        if (bytes.length != length || !digest(bytes).equals(expected)) {
            throw new IllegalStateException("Private object integrity check failed");
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }
}
