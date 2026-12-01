package com.smartelectronicsupermarket.online.dto;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CreateAssistedOnlineOrderRequest(
        @JsonProperty("store_id") UUID storeId,
        @JsonProperty("warehouse_id") UUID warehouseId,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("idempotency_key") Object idempotencyKey,
        List<AssistedOnlineOrderItemRequest> items) {

    public record AssistedOnlineOrderItemRequest(
            @JsonProperty("product_id") UUID productId,
            int quantity) {
    }
}
