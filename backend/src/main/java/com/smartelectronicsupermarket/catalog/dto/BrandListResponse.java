package com.smartelectronicsupermarket.catalog.dto;

import java.util.List;

public record BrandListResponse(
        List<BrandResponse> items,
        int count) {
}
