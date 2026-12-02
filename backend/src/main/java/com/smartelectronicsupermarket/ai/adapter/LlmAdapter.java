package com.smartelectronicsupermarket.ai.adapter;

import java.util.List;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

public interface LlmAdapter {

    String getProviderName();

    /** Returns SKU + reason only. Price, stock and identifiers are resolved from the database. */
    CallResult generateCrossSell(List<String> skuIds, String storeId);

    String modelVersion();

    /** True only for an adapter that calls a real model over the network (mode LIVE); mocks return false. */
    default boolean isExternalProvider() {
        return false;
    }

    /** A catalog-aware adapter receives the cart and the in-stock options instead of bare SKUs. */
    default boolean usesCatalog() {
        return false;
    }

    default CallResult generateCrossSell(List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
        return generateCrossSell(cart.stream().map(CatalogItem::sku).toList(), storeId);
    }

    /** Quota guard: false means "do not call now"; the service falls back to rules without counting a failure. */
    default boolean tryAcquireCall() {
        return true;
    }

    record CatalogItem(String sku, String name, String category) {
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
