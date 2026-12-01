package com.smartelectronicsupermarket.logistics.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PendingDeliveryOrderResponse(
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_code") String orderCode,
        @JsonProperty("store_id") UUID storeId,
        String channel,
        @JsonProperty("total_amount") BigDecimal totalAmount,
        @JsonProperty("paid_at") Instant paidAt,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("customer_name") String customerName,
        @JsonProperty("masked_customer_phone") String maskedCustomerPhone,
        @JsonProperty("customer_address") String customerAddress,
        @JsonProperty("requires_installation") boolean requiresInstallation,
        @JsonProperty("sold_device_count") int soldDeviceCount,
        @JsonProperty("previous_delivery_status") String previousDeliveryStatus) {
}
