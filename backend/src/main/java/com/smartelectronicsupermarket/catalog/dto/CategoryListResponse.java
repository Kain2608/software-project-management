package com.smartelectronicsupermarket.catalog.dto;

import java.util.List;

public record CategoryListResponse(
        List<CategoryResponse> items,
        int count) {
}
