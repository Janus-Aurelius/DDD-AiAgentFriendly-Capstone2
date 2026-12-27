package com.retail.pim.bootstrap.security;

import java.util.ArrayList;
import java.util.Map;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/** Trusted issuer and client mapping for PIM access tokens. Imported by an authorized runtime. */
public final class PimJwtIdentity {

    public enum ActorType { HUMAN, MACHINE }

    public record Actor(String issuer, String subject, ActorType type) {}

    private final String issuer;
    private final String audience;
    private final Map<String, ActorType> clients;

    public PimJwtIdentity(String issuer, String audience, Map<String, ActorType> clients) {
        Assert.hasText(issuer, "PIM token issuer is required");
        Assert.hasText(audience, "PIM audience is required");
        Assert.notEmpty(clients, "At least one trusted PIM client is required");
        clients.keySet().forEach(client -> Assert.hasText(client, "Trusted PIM client ID is required"));
        this.issuer = issuer;
        this.audience = audience;
        this.clients = Map.copyOf(clients);
    }

    public JwtDecoder decoder(String jwkSetUri) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), this::validatePimClaims));
        return token -> {
            try {
                return decoder.decode(token);
            } catch (BadJwtException rejected) {
                throw rejected;
            } catch (JwtException unavailable) {
                throw new BadJwtException("PIM access token could not be verified", unavailable);
            }
        };
    }

    public JwtAuthenticationConverter authenticationConverter() {
        var scopes = new JwtGrantedAuthoritiesConverter();
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            var authorities = new ArrayList<>(scopes.convert(jwt));
            authorities.add(new SimpleGrantedAuthority("ACTOR_" + actor(jwt).type().name()));
            return authorities;
        });
        return converter;
    }

    /** Derive attribution from a JWT already authenticated by this boundary. */
    public Actor actor(Jwt authenticated) {
        var actorType = clients.get(authenticated.getClaimAsString("azp"));
        return new Actor(issuer, authenticated.getSubject(), actorType);
    }

    private OAuth2TokenValidatorResult validatePimClaims(Jwt jwt) {
        var audiences = jwt.getAudience();
        String clientId = jwt.getClaimAsString("azp");
        if (audiences != null && audiences.contains(audience)
                && jwt.getExpiresAt() != null
                && StringUtils.hasText(jwt.getSubject())
                && "Bearer".equals(jwt.getClaimAsString("typ"))
                && clientId != null && clients.containsKey(clientId)) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "Invalid PIM access token", null));
    }
}
