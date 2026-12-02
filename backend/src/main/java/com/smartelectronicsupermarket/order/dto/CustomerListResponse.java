package com.smartelectronicsupermarket.order.dto;

import java.util.List;

public record CustomerListResponse(
        List<CustomerLookupResponse> items,
        int count) {
}
