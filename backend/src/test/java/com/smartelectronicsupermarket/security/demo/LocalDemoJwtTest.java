package com.smartelectronicsupermarket.security.demo;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocalDemoJwtTest {
    @Test
    void signsWithRsaAndPublishesOnlyPublicKey() throws Exception {
        LocalDemoJwt issuer = new LocalDemoJwt();
        SignedJWT jwt = SignedJWT.parse(issuer.issue("verified-demo-subject"));
        RSAKey key = (RSAKey) JWKSet.parse(issuer.publicJwks()).getKeys().getFirst();
        assertFalse(key.isPrivate());
        assertEquals(JWSAlgorithm.RS256, jwt.getHeader().getAlgorithm());
        assertEquals(key.getKeyID(), jwt.getHeader().getKeyID());
        assertTrue(jwt.verify(new RSASSAVerifier(key)));
        assertEquals(LocalDemoJwt.ISSUER, jwt.getJWTClaimsSet().getIssuer());
        assertTrue(jwt.getJWTClaimsSet().getAudience().contains(LocalDemoJwt.AUDIENCE));
        assertEquals("verified-demo-subject", jwt.getJWTClaimsSet().getSubject());
        assertTrue(jwt.getJWTClaimsSet().getExpirationTime().after(Date.from(Instant.now())));
        long ttl = jwt.getJWTClaimsSet().getExpirationTime().getTime() - jwt.getJWTClaimsSet().getIssueTime().getTime();
        assertEquals(LocalDemoJwt.TTL_SECONDS * 1000L, ttl);
    }

    @Test
    void anotherStartupKeyCannotVerifyPreviousToken() throws Exception {
        LocalDemoJwt first = new LocalDemoJwt();
        LocalDemoJwt second = new LocalDemoJwt();
        SignedJWT jwt = SignedJWT.parse(first.issue("verified-demo-subject"));
        RSAKey wrongKey = (RSAKey) JWKSet.parse(second.publicJwks()).getKeys().getFirst();
        assertFalse(jwt.verify(new RSASSAVerifier(wrongKey)));
    }
}
