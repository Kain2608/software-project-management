package com.smartelectronicsupermarket.logistics.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record DeliveryDetailResponse(
        DeliverySummaryResponse delivery,
        List<DeliveryDeviceItem> devices,
        List<DeliveryAuditEvent> timeline) {

    public record DeliveryDeviceItem(
            @JsonProperty("device_id") UUID deviceId,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("product_name") String productName,
            @JsonProperty("masked_serial") String maskedSerial,
            @JsonProperty("device_status") String deviceStatus,
            @JsonProperty("requires_installation") boolean requiresInstallation) {
    }

    public record DeliveryAuditEvent(
            UUID id,
            String source,
            @JsonProperty("event_type") String eventType,
            String status,
            @JsonProperty("occurred_at") Instant occurredAt,
            @JsonProperty("actor_name") String actorName) {
    }
}
