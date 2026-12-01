package com.smartelectronicsupermarket.ai.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonProperty;

public record CrossSellResult(
        @JsonProperty("suggestions") List<CrossSellItem> suggestions,
        @JsonProperty("source") String source, // "AI", "CACHE", "RULE_FALLBACK" per D52
        @JsonProperty("took_ms") long tookMs,
        @JsonProperty("recommendation_ids") Map<UUID, UUID> recommendationIds
) {
    public CrossSellResult(List<CrossSellItem> suggestions, String source, long tookMs) {
        this(suggestions, source, tookMs, Map.of());
    }
    public CrossSellResult {
        if (suggestions == null) {
            suggestions = List.of();
        }
        if (source == null || (!source.equals("AI") && !source.equals("CACHE") && !source.equals("RULE_FALLBACK"))) {
            throw new IllegalArgumentException("source must be one of: AI, CACHE, RULE_FALLBACK");
        }
    }
}
