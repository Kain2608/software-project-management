package com.smartelectronicsupermarket.order.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OrderListResponse(
        List<OrderSummaryResponse> items,
        int count,
        @JsonProperty("total_count") long totalCount,
        int limit,
        int offset) {
}
