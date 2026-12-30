package com.retail.pim.bootstrap.security;

import com.retail.pim.catalog.application.facades.CatalogReleaseHistory.Release;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Internal PIM assembly. Grants come from the operator and tokens from the authenticated boundary. */
public final class PimReleaseCommands {
    public record Grant(Publisher publisher, UUID familyId, String market, String channel) {}

    private final PimJwtIdentity identity;
    private final PimCommandFailures failures;
    private final ProductLifecycleService catalog;
    private final Set<Grant> grants;

    public PimReleaseCommands(PimJwtIdentity identity, PimCommandFailures failures, ProductLifecycleService catalog, Set<Grant> grants) {
        this.identity = identity;
        this.failures = java.util.Objects.requireNonNull(failures);
        this.catalog = catalog;
        this.grants = Set.copyOf(grants);
    }

    public Release publish(JwtAuthenticationToken authentication, UUID familyId, String market, String channel) {
        return failures.record(PimCommandFailures.Operation.RELEASE_PUBLISH, identity, authentication,
                () -> publishChecked(authentication, familyId, market, channel));
    }

    private Release publishChecked(JwtAuthenticationToken authentication, UUID familyId, String market, String channel) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw denied();
        }
        var actor = identity.actor(authentication.getToken());
        var publisher = new Publisher(actor.issuer(), actor.subject());
        String marketCode = scope(market);
        String channelCode = scope(channel);
        if (actor.type() != ActorType.HUMAN
                || !actor.issuer().equals(authentication.getToken().getClaimAsString("iss"))
                || !grants.contains(new Grant(publisher, familyId, marketCode, channelCode))) {
            throw denied();
        }
        return catalog.publishReviewed(familyId, marketCode, channelCode, publisher);
    }

    private static String scope(String value) {
        if (value == null || value.isBlank()) {
            throw denied();
        }
        String code = value.strip().toUpperCase(Locale.ROOT);
        if ("GLOBAL".equals(code) || "ALL".equals(code)) {
            throw denied();
        }
        return code;
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Release command is not permitted");
    }
}
