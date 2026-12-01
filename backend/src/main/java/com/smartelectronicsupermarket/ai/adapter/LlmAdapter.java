package com.smartelectronicsupermarket.ai.adapter;

import java.util.List;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

public interface LlmAdapter {

    String getProviderName();

    /** Returns SKU + reason only. Price, stock and identifiers are resolved from the database. */
    CallResult generateCrossSell(List<String> skuIds, String storeId);

    String modelVersion();

    default boolean isExternalProvider() {
        return false;
    }

    record CallResult(List<CrossSellCandidate> candidates, LlmCallLog callLog) {
        public CallResult {
            candidates = List.copyOf(candidates);
        }
    }

    record LlmCallLog(
            String provider,
            String modelVersion,
            long durationMs,
            int promptTokens,
            int completionTokens,
            boolean success,
            String errorMessage
    ) {}
}
