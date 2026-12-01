package com.smartelectronicsupermarket.order.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OrderActionResponse(
        @JsonProperty("order_id") UUID orderId,
        String status,
        boolean expired,
        String message) {
}
