package com.retail.pim.bootstrap;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority;

@SpringBootTest(classes = {PimApplication.class, PimIdentityTest.IdentityFixture.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.active=standalone")
class PimIdentityTest {

    private static final String ISSUER = "https://identity.example.invalid/course";
    private static final String AUDIENCE = "pim-fixture";
    private static final RSAKey FIRST_KEY = key("first");
    private static final AtomicReference<RSAKey> SERVED_KEY = new AtomicReference<>(FIRST_KEY);
    private static final HttpServer JWKS = startIssuerFixture();

    @Autowired
    private TestRestTemplate http;

    @AfterAll
    static void stopIssuerFixture() {
        JWKS.stop(0);
    }

    @Test
    void verifiesAccessTokensAndDerivesTheActorInsteadOfTrustingTheBody() {
        var human = token(FIRST_KEY, ISSUER, AUDIENCE, "steward-client", "steward-id", "steward", "Bearer", 180);
        var machine = token(FIRST_KEY, ISSUER, AUDIENCE, "machine-client", "service-id", "machine", "Bearer", 180);

        assertThat(call("/identity-fixture/human", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call("/identity-fixture/machine", human).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("/identity-fixture/human", machine).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var humanWithMachineScope = token(FIRST_KEY, ISSUER, AUDIENCE,
                "steward-client", "steward-id", "machine", "Bearer", 180);
        assertThat(call("/identity-fixture/machine", humanWithMachineScope).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        var spoofed = call("/identity-fixture/human", human);
        assertThat(spoofed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(spoofed.getBody()).contains("steward-id", "HUMAN").doesNotContain("spoofed");
        var authenticatedService = call("/identity-fixture/machine", machine);
        assertThat(authenticatedService.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(authenticatedService.getBody()).contains("service-id", "MACHINE").doesNotContain("spoofed");

        for (String invalid : List.of(
                token(FIRST_KEY, "https://wrong.example.invalid", AUDIENCE, "steward-client", "user", "steward", "Bearer", 180),
                token(FIRST_KEY, ISSUER, "other-audience", "steward-client", "user", "steward", "Bearer", 180),
                token(FIRST_KEY, ISSUER, AUDIENCE, "other-client", "user", "steward", "Bearer", 180),
                token(FIRST_KEY, ISSUER, AUDIENCE, "steward-client", "user", "steward", "ID", 180),
                token(FIRST_KEY, ISSUER, AUDIENCE, "steward-client", "user", "steward", "Bearer", -180),
                token(FIRST_KEY, ISSUER, AUDIENCE, "steward-client", "user", "steward", "Bearer", 360, 180),
                token(key("first"), ISSUER, AUDIENCE, "steward-client", "user", "steward", "Bearer", 180))) {
            assertThat(call("/identity-fixture/human", invalid).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        var rotated = key("rotated");
        SERVED_KEY.set(rotated);
        var fresh = token(rotated, ISSUER, AUDIENCE, "steward-client", "steward-id", "steward", "Bearer", 180);
        assertThat(call("/identity-fixture/human", fresh).getStatusCode()).isEqualTo(HttpStatus.OK);

        SERVED_KEY.set(null);
        var unknown = token(key("unavailable"), ISSUER, AUDIENCE, "steward-client", "user", "steward", "Bearer", 180);
        var unavailable = call("/identity-fixture/human", unknown);
        assertThat(unavailable.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(Objects.toString(unavailable.getBody(), "")).doesNotContain("steward-id", "spoofed");
    }

    private ResponseEntity<String> call(String path, String token) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>("{\"requestedBy\":\"spoofed\"}", headers), String.class);
    }

    private static String token(RSAKey key, String issuer, String audience, String client, String subject,
                                String scope, String type, long lifetimeSeconds) {
        return token(key, issuer, audience, client, subject, scope, type, lifetimeSeconds, -300);
    }

    private static String token(RSAKey key, String issuer, String audience, String client, String subject,
                                String scope, String type, long lifetimeSeconds, long notBeforeSeconds) {
        Instant now = Instant.now();
        var encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject(subject)
                .claim("azp", client).claim("scope", scope).claim("typ", type)
                .issuedAt(now.minusSeconds(300)).notBefore(now.plusSeconds(notBeforeSeconds))
                .expiresAt(now.plusSeconds(lifetimeSeconds)).build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static RSAKey key(String id) {
        try {
            return new RSAKeyGenerator(2048).keyID(id).generate();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot generate disposable fixture key", ex);
        }
    }

    private static HttpServer startIssuerFixture() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/keys", exchange -> {
                var key = SERVED_KEY.get();
                if (key == null) {
                    exchange.sendResponseHeaders(503, -1);
                } else {
                    byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot start loopback key fixture", ex);
        }
    }

    @EnableWebSecurity
    static class IdentityFixture {

        @Bean
        PimJwtIdentity identity() {
            return new PimJwtIdentity(ISSUER, AUDIENCE,
                    Map.of("steward-client", ActorType.HUMAN, "machine-client", ActorType.MACHINE));
        }

        @Bean
        SecurityFilterChain identityFixtureSecurity(HttpSecurity http, PimJwtIdentity identity) throws Exception {
            String jwks = "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/keys";
            return http.csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(routes -> routes
                            .requestMatchers("/identity-fixture/human")
                            .access(AuthorizationManagers.allOf(hasAuthority("ACTOR_HUMAN"), hasAuthority("SCOPE_steward")))
                            .requestMatchers("/identity-fixture/machine")
                            .access(AuthorizationManagers.allOf(hasAuthority("ACTOR_MACHINE"), hasAuthority("SCOPE_machine")))
                            .anyRequest().denyAll())
                    .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(identity.decoder(jwks))
                            .jwtAuthenticationConverter(identity.authenticationConverter())))
                    .build();
        }

        @Bean
        RouterFunction<ServerResponse> identityFixtureRoutes(PimJwtIdentity identity) {
            return RouterFunctions.route()
                    .POST("/identity-fixture/human", request -> ServerResponse.ok().body(actor(identity)))
                    .POST("/identity-fixture/machine", request -> ServerResponse.ok().body(actor(identity)))
                    .build();
        }

        private PimJwtIdentity.Actor actor(PimJwtIdentity identity) {
            var authenticated = (JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication();
            return identity.actor(authenticated.getToken());
        }
    }
}
