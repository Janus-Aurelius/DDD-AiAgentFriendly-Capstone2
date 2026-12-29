package com.retail.pim.bootstrap;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class JourneyIdentityFixture implements AutoCloseable {
    private final HttpServer server;
    private final PimJwtIdentity identity;
    private final String issuer;
    private final NimbusJwtEncoder encoder;
    private final JwtDecoder decoder;

    JourneyIdentityFixture(PimJwtIdentity identity, String issuer) throws Exception {
        this.identity = identity;
        this.issuer = issuer;
        RSAKey key = new RSAKeyGenerator(2048).keyID("journey").generate();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
        byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/jwks", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                exchange.getResponseBody().write(jwks);
            }
        });
        server.start();
        decoder = identity.decoder("http://127.0.0.1:" + server.getAddress().getPort() + "/jwks");
    }

    String token(String client, String subject) {
        return token(client, subject, java.time.Duration.ofMinutes(5));
    }

    String token(String client, String subject, java.time.Duration lifetime) {
        var now = Instant.now();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("journey").build();
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of("pim")).subject(subject)
                .issuedAt(now).expiresAt(now.plus(lifetime)).claim("typ", "Bearer").claim("azp", client).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    JwtAuthenticationToken authenticate(String header) {
        if (!header.startsWith("Bearer ")) {
            return null;
        }
        return (JwtAuthenticationToken) identity.authenticationConverter().convert(decoder.decode(header.substring(7)));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
