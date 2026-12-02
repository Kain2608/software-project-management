package com.smartelectronicsupermarket.online.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AssistedOnlineOrderResponse(
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_code") String orderCode,
        @JsonProperty("idempotency_key") UUID idempotencyKey,
        @JsonProperty("store_id") UUID storeId,
        @JsonProperty("warehouse_id") UUID warehouseId,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("customer_name") String customerName,
        @JsonProperty("masked_customer_phone") String maskedCustomerPhone,
        String channel,
        String status,
        @JsonProperty("total_amount") BigDecimal totalAmount,
        @JsonProperty("hold_expires_at") Instant holdExpiresAt,
        @JsonProperty("created_at") Instant createdAt,
        boolean replayed,
        @JsonProperty("assisted_by_staff") boolean assistedByStaff,
        List<LineItem> items,
        @JsonProperty("allocated_devices") List<AllocatedDevice> allocatedDevices) {

    public record LineItem(
            @JsonProperty("order_item_id") UUID orderItemId,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("product_name") String productName,
            int quantity,
            @JsonProperty("unit_price") BigDecimal unitPrice,
            @JsonProperty("line_total") BigDecimal lineTotal,
            @JsonProperty("requires_installation") boolean requiresInstallation) {
    }

    public record AllocatedDevice(
            @JsonProperty("device_id") UUID deviceId,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("masked_serial") String maskedSerial,
            String status) {
    }
}
