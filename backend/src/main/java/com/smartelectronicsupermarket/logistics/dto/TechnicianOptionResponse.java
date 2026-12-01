package com.smartelectronicsupermarket.logistics.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TechnicianOptionResponse(
        UUID id,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("store_id") UUID storeId,
        boolean active,
        @JsonProperty("active_assignments") int activeAssignments) {
}
