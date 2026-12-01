package com.smartelectronicsupermarket.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OrderDetailResponse(
        OrderSummaryResponse order,
        List<OrderLineItemDetail> items,
        List<OrderDeviceDetail> devices,
        List<OrderPaymentDetail> payments,
        List<OrderDeliveryDetail> deliveries,
        OrderInvoiceDetail invoice,
        List<OrderTimelineEvent> timeline) {

    public record OrderLineItemDetail(
            UUID id,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("product_name") String productName,
            int quantity,
            @JsonProperty("unit_price") BigDecimal unitPrice,
            @JsonProperty("line_total") BigDecimal lineTotal,
            @JsonProperty("requires_installation") boolean requiresInstallation) {
    }

    public record OrderDeviceDetail(
            @JsonProperty("device_id") UUID deviceId,
            @JsonProperty("order_item_id") UUID orderItemId,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("masked_serial") String maskedSerial,
            @JsonProperty("masked_imei") String maskedImei,
            @JsonProperty("device_status") String deviceStatus,
            boolean active) {
    }

    public record OrderPaymentDetail(
            UUID id,
            String method,
            String status,
            BigDecimal amount,
            @JsonProperty("provider_reference") String providerReference,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("captured_at") Instant capturedAt) {
    }

    public record OrderDeliveryDetail(
            UUID id,
            String status,
            @JsonProperty("address_snapshot") String addressSnapshot,
            @JsonProperty("scheduled_at") Instant scheduledAt,
            @JsonProperty("scheduled_end_at") Instant scheduledEndAt,
            @JsonProperty("delivered_at") Instant deliveredAt,
            @JsonProperty("technician_id") UUID technicianId,
            @JsonProperty("technician_name") String technicianName,
            @JsonProperty("assignment_status") String assignmentStatus,
            @JsonProperty("result_reference") String resultReference) {
    }

    public record OrderInvoiceDetail(
            UUID id,
            String number,
            BigDecimal amount,
            String status,
            @JsonProperty("issued_at") Instant issuedAt) {
    }

    public record OrderTimelineEvent(
            UUID id,
            String source,
            @JsonProperty("event_type") String eventType,
            String status,
            @JsonProperty("occurred_at") Instant occurredAt,
            @JsonProperty("actor_name") String actorName) {
    }
}
