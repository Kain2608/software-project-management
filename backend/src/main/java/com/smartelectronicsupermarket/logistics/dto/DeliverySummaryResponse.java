package com.smartelectronicsupermarket.logistics.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record DeliverySummaryResponse(
        @JsonProperty("delivery_id") UUID deliveryId,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_code") String orderCode,
        @JsonProperty("store_id") UUID storeId,
        String channel,
        @JsonProperty("customer_name") String customerName,
        @JsonProperty("masked_customer_phone") String maskedCustomerPhone,
        @JsonProperty("address_snapshot") String addressSnapshot,
        @JsonProperty("scheduled_at") Instant scheduledAt,
        @JsonProperty("scheduled_end_at") Instant scheduledEndAt,
        @JsonProperty("delivered_at") Instant deliveredAt,
        @JsonProperty("delivery_status") String deliveryStatus,
        @JsonProperty("technician_id") UUID technicianId,
        @JsonProperty("technician_name") String technicianName,
        @JsonProperty("assignment_status") String assignmentStatus,
        @JsonProperty("result_reference") String resultReference,
        @JsonProperty("device_count") int deviceCount) {
}
