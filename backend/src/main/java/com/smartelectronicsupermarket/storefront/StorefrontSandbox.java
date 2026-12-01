package com.smartelectronicsupermarket.storefront;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SandboxCallbackSignature;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping(StorefrontSecurity.ROOT)
@Profile("postgresql & storefront-lab & !local-demo")
@ConditionalOnProperty(name = {"sasms.features.storefront.enabled", "sasms.features.storefront-sandbox.enabled"}, havingValue = "true")
class StorefrontSandbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final byte[] secret;

    StorefrontSandbox(JdbcTemplate jdbc, ObjectMapper json, Environment profiles,
            @Value("${sasms.storefront.sandbox-secret}") String secret) {
        if (!isolatedProfile(profiles) || !secret.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException("Storefront sandbox requires the isolated profile set and a 256-bit key");
        }
        this.jdbc = jdbc;
        this.json = json;
        this.secret = HexFormat.of().parseHex(secret);
    }

    static boolean isolatedProfile(Environment environment) {
        return Set.of("postgresql", "storefront-lab").equals(Set.of(environment.getActiveProfiles()));
    }

    @PostMapping("/orders/{order}/payments")
    @Transactional
    ResponseEntity<Payment> initiate(Authentication authentication, @PathVariable UUID order, @RequestBody Method request) {
        UUID owner = StorefrontController.customer(authentication);
        if (!"CARD".equals(request.method()) && !"BANK_TRANSFER".equals(request.method())) {
            throw new IllegalArgumentException("Unsupported sandbox method");
        }
        UUID payment = jdbc.queryForObject("SELECT storefront.begin_payment(?,?,?)", UUID.class, owner, order, request.method());
        return StorefrontController.privateResponse(jdbc.queryForObject("""
                SELECT p.amount,p.status FROM sasms.payments p JOIN storefront.checkouts c ON c.order_id=p.order_id
                WHERE p.id=? AND p.order_id=? AND c.customer_id=?
                """, (rs, n) -> new Payment(payment, order, rs.getBigDecimal("amount"), rs.getString("status"), true),
                payment, order, owner));
    }

    @PostMapping(value = "/sandbox/callback", consumes = "application/json")
    ResponseEntity<Void> callback(HttpServletRequest request,
            @RequestHeader("X-Sandbox-Timestamp") String timestamp,
            @RequestHeader("X-Sandbox-Signature") String signature) throws IOException {
        byte[] body = request.getInputStream().readNBytes(1025);
        authenticate(timestamp, signature, body, Instant.now().getEpochSecond(), secret);
        Event event = json.readValue(body, Event.class);
        if (event.orderId() == null || event.paymentId() == null || event.amount() == null
                || event.amount().signum() <= 0 || event.amount().scale() > 2 || event.amount().precision() > 14
                || !Set.of("CAPTURED", "FAILED", "TIMEOUT").contains(event.outcome() == null ? "" : event.outcome())) {
            throw new IllegalArgumentException("Invalid sandbox event");
        }
        jdbc.queryForList("SELECT storefront.payment_callback(?,?,?,?)",
                event.orderId(), event.paymentId(), event.amount(), event.outcome());
        return ResponseEntity.noContent().build();
    }

    static void authenticate(String timestamp, String signature, byte[] body, long now, byte[] secret) {
        SandboxCallbackSignature.authenticate(timestamp,signature,body,now,secret);
    }

    record Method(String method) {}
    record Payment(UUID paymentId, UUID orderId, BigDecimal amount, String status, boolean sandbox) {}
    record Event(UUID orderId, UUID paymentId, BigDecimal amount, String outcome) {}
}
