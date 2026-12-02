package com.smartelectronicsupermarket.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OrderSummaryResponse(
        UUID id,
        String code,
        @JsonProperty("store_id") UUID storeId,
        @JsonProperty("store_code") String storeCode,
        @JsonProperty("warehouse_id") UUID warehouseId,
        @JsonProperty("warehouse_code") String warehouseCode,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("customer_code") String customerCode,
        @JsonProperty("customer_name") String customerName,
        @JsonProperty("masked_customer_phone") String maskedCustomerPhone,
        String channel,
        String status,
        @JsonProperty("total_amount") BigDecimal totalAmount,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("hold_expires_at") Instant holdExpiresAt,
        @JsonProperty("paid_at") Instant paidAt,
        @JsonProperty("latest_payment_status") String latestPaymentStatus,
        @JsonProperty("latest_payment_method") String latestPaymentMethod,
        @JsonProperty("delivery_status") String deliveryStatus,
        @JsonProperty("requires_installation") boolean requiresInstallation) {
    public OrderSummaryResponse withoutPaymentDetails() {
        return new OrderSummaryResponse(id, code, storeId, storeCode, warehouseId, warehouseCode,
                customerId, customerCode, customerName, maskedCustomerPhone, channel, status,
                totalAmount, createdAt, holdExpiresAt, paidAt, null, null, deliveryStatus,
                requiresInstallation);
    }
}
