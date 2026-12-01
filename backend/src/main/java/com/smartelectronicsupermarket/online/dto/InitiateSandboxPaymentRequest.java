package com.smartelectronicsupermarket.online.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record InitiateSandboxPaymentRequest(String method) {

    public record SandboxPaymentCallbackRequest(
            String outcome,
            @JsonProperty("provider_reference") String providerReference,
            @JsonProperty("expected_amount") BigDecimal expectedAmount) {
    }

    public record OnlineSandboxPaymentResponse(
            @JsonProperty("payment_id") UUID paymentId,
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("order_status") String orderStatus,
            String method,
            @JsonProperty("payment_status") String paymentStatus,
            BigDecimal amount,
            @JsonProperty("provider_reference") String providerReference,
            @JsonProperty("invoice_number") String invoiceNumber,
            @JsonProperty("hold_expires_at") Instant holdExpiresAt,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("captured_at") Instant capturedAt,
            @JsonProperty("idempotent_replay") boolean idempotentReplay,
            boolean simulated,
            @JsonProperty("simulation_disclaimer") String simulationDisclaimer) {
    }
}
