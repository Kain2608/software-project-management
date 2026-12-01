package com.smartelectronicsupermarket.order.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CustomerLookupResponse(
        UUID id,
        String code,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("masked_phone") String maskedPhone,
        String address) {
}
