package com.smartelectronicsupermarket.ai.adapter;

import java.util.List;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

public interface LlmAdapter {

    String getProviderName();

    /** Returns SKU + reason only. Price, stock and identifiers are resolved from the database. */
    List<CrossSellCandidate> generateCrossSell(List<String> skuIds, String storeId);

    /**
     * True when the adapter must be told what the warehouse can actually sell. A real model does not know the
     * store's catalog, so without this list it would invent SKUs that the database check then drops.
     */
    default boolean usesCatalog() {
        return false;
    }

    /**
     * Catalog-aware variant: {@code cart} describes the cart lines, {@code options} the active, in-stock products of
     * the warehouse that are not in the cart. A suggestion outside {@code options} must not be returned.
     * Simulated adapters ignore the catalog.
     */
    default List<CrossSellCandidate> generateCrossSell(
            List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
        return generateCrossSell(cart.stream().map(CatalogItem::sku).toList(), storeId);
    }

    LlmCallLog getLastCallLog();

    /** Product facts sent to a model: SKU, display name and category only (no price, stock, customer data). */
    record CatalogItem(String sku, String name, String category) {}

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
