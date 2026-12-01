package com.smartelectronicsupermarket.storefront;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class StorefrontSandboxTest {
    private static final byte[] SIGNING_FIXTURE = new byte[32];
    private static final byte[] BODY = "{\"outcome\":\"CAPTURED\"}".getBytes(StandardCharsets.US_ASCII);
    private static final long NOW = 1_700_000_000;

    @Test
    void verifiesExactSignedBody() throws Exception {
        StorefrontSandbox.authenticate(Long.toString(NOW), sign(NOW, BODY), BODY, NOW, SIGNING_FIXTURE);
    }

    @Test
    void rejectsDifferentBodyAndInvalidSignature() throws Exception {
        String signature = sign(NOW, BODY);
        unauthorized(Long.toString(NOW), signature, "{}".getBytes(StandardCharsets.US_ASCII));
        unauthorized(Long.toString(NOW), "f".repeat(64), BODY);
    }

    @Test
    void rejectsOldAndFutureTimestampAndOversize() throws Exception {
        unauthorized(Long.toString(NOW - 301), sign(NOW - 301, BODY), BODY);
        unauthorized(Long.toString(NOW + 31), sign(NOW + 31, BODY), BODY);
        var large = new byte[1025];
        unauthorized(Long.toString(NOW), sign(NOW, large), large);
    }

    @Test
    void refusesMixedProfileOrMissingKey() {
        var profiles = new MockEnvironment();
        profiles.setActiveProfiles("postgresql", "storefront-lab", "staging");
        assertThrows(IllegalStateException.class, () -> new StorefrontSandbox(null, null, profiles, "0".repeat(64)));
        profiles.setActiveProfiles("postgresql", "storefront-lab");
        assertThrows(IllegalStateException.class, () -> new StorefrontSandbox(null, null, profiles, ""));
    }

    @Test
    void checkoutRequiresSandboxFlagAndApprovedProfilesBeforeAnyDbCall() {
        var profiles = new MockEnvironment();
        profiles.setActiveProfiles("postgresql", "staging");
        var staging = new StorefrontController(null, profiles, true);
        profiles.setActiveProfiles("postgresql", "storefront-lab");
        var sandboxOff = new StorefrontController(null, profiles, false);
        for (var controller : new StorefrontController[]{staging, sandboxOff}) {
            var failure = assertThrows(ResponseStatusException.class,
                    () -> controller.create(null, null, UUID.randomUUID(), null));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        }
    }

    private static void unauthorized(String timestamp, String signature, byte[] body) {
        var error = assertThrows(ResponseStatusException.class,
                () -> StorefrontSandbox.authenticate(timestamp, signature, body, NOW, SIGNING_FIXTURE));
        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatusCode());
    }

    private static String sign(long timestamp, byte[] body) throws Exception {
        var hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(SIGNING_FIXTURE, "HmacSHA256"));
        hmac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
        return HexFormat.of().formatHex(hmac.doFinal(body));
    }
}
