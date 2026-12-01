package com.smartelectronicsupermarket.common.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class SandboxCallbackSignature {
    private SandboxCallbackSignature() {}

    public static void authenticate(String timestamp, String signature, byte[] body, long now, byte[] secret) {
        if (body.length <= 1024 && timestamp.matches("[0-9]{1,11}") && signature.matches("[0-9a-f]{64}")) {
            long received = Long.parseLong(timestamp);
            if (received >= now - 300 && received <= now + 30) {
                try {
                    Mac mac = Mac.getInstance("HmacSHA256");
                    mac.init(new SecretKeySpec(secret, "HmacSHA256"));
                    mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
                    if (MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature))) return;
                } catch (GeneralSecurityException error) {
                    throw new IllegalStateException("Sandbox signature verifier is unavailable", error);
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
