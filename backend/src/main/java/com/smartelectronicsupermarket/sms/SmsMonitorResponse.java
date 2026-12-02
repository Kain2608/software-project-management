package com.smartelectronicsupermarket.sms;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SmsMonitorResponse(
        @JsonProperty("sms_mode") String smsMode,
        @JsonProperty("provider_configured") boolean providerConfigured,
        @JsonProperty("simulation_notice") String simulationNotice,
        List<SmsOutboxItemResponse> items,
        int count) {

    public record SmsOutboxItemResponse(
            UUID id,
            @JsonProperty("aggregate_type") String aggregateType,
            @JsonProperty("aggregate_id") UUID aggregateId,
            @JsonProperty("event_type") String eventType,
            @JsonProperty("notification_status") String notificationStatus,
            int attempts,
            @JsonProperty("max_attempts") int maxAttempts,
            @JsonProperty("masked_destination") String maskedDestination,
            @JsonProperty("provider_reference") String providerReference,
            @JsonProperty("error_code") String errorCode,
            @JsonProperty("store_id") UUID storeId,
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("order_code") String orderCode,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("published_at") Instant publishedAt,
            @JsonProperty("can_requeue") boolean canRequeue) {
    }

    public record SmsRequeueResponse(
            @JsonProperty("event_id") UUID eventId,
            @JsonProperty("notification_status") String notificationStatus,
            int attempts,
            String message) {
    }
}
