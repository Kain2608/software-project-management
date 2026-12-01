package com.smartelectronicsupermarket.online.controller;

import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest.OnlineSandboxPaymentResponse;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest.SandboxPaymentCallbackRequest;
import com.smartelectronicsupermarket.online.service.OnlineSandboxPaymentService;
import com.smartelectronicsupermarket.online.service.OnlineSandboxPaymentService.InitiatedPaymentResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(OnlineSandboxPaymentController.LocalDemoOnly.class)
@RequestMapping("/api/v1/online/assisted-orders")
@ConditionalOnProperty(
        prefix = "sasms.features.online-payment-sandbox",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class OnlineSandboxPaymentController {

    static final class LocalDemoOnly implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Set.of(context.getEnvironment().getActiveProfiles()).equals(Set.of("local-demo", "postgresql"));
        }
    }

    private final OnlineSandboxPaymentService service;

    public OnlineSandboxPaymentController(OnlineSandboxPaymentService service) {
        this.service = service;
    }

    @PostMapping("/{orderId}/payments/sandbox/initiate")
    public ResponseEntity<OnlineSandboxPaymentResponse> initiate(
            @PathVariable UUID orderId,
            @RequestBody(required = false) InitiateSandboxPaymentRequest request,
            Authentication authentication) {
        String method = request == null ? null : request.method();
        InitiatedPaymentResult result = service.initiateSandboxPayment(
                orderId,
                method,
                TrustedActorAccess.actorId(authentication));
        if (result.replayed()) {
            return ResponseEntity.ok(result.response());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.response());
    }

    @PostMapping("/{orderId}/payments/{paymentId}/sandbox/callback")
    public OnlineSandboxPaymentResponse callback(
            @PathVariable UUID orderId,
            @PathVariable UUID paymentId,
            @RequestBody(required = false) SandboxPaymentCallbackRequest request,
            Authentication authentication) {
        return service.applySandboxCallback(
                orderId,
                paymentId,
                request,
                TrustedActorAccess.actorId(authentication));
    }
}
