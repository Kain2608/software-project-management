package com.smartelectronicsupermarket.catalog.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CategoryResponse(
        @JsonProperty("category_id") UUID categoryId,
        @JsonProperty("parent_id") UUID parentId,
        String name) {
}
