package com.smartelectronicsupermarket.security.demo;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

/** Ephemeral RSA key. Restart invalidates all local-demo tokens. */
@Component
@Profile("local-demo")
public class LocalDemoJwt {
    static final String ISSUER = "http://127.0.0.1:8080/local-demo";
    static final String AUDIENCE = "sasms-api";
    static final String JWKS = "http://127.0.0.1:8080/api/v1/auth/jwks";
    static final long TTL_SECONDS = 600;
    private final RSAKey key;

    public LocalDemoJwt() {
        try {
            key = new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot initialize demo JWT signing key", e);
        }
    }

    String issue(String subject) {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(subject)
                .audience(AUDIENCE).issueTime(Date.from(now))
                .notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(TTL_SECONDS)))
                .jwtID(UUID.randomUUID().toString()).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot sign demo token", e);
        }
    }

    Map<String, Object> publicJwks() {
        return Map.of("keys", List.of(key.toPublicJWK().toJSONObject()));
    }
}
