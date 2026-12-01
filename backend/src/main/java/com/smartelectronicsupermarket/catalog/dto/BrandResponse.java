package com.smartelectronicsupermarket.catalog.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record BrandResponse(
        @JsonProperty("brand_id") UUID brandId,
        String name) {
}
