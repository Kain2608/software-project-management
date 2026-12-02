package com.smartelectronicsupermarket.ai.data;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Authoritative database reads for AI cross-sell (D52 v2 section 2.3). */
public interface AiCrossSellDataAccess {

    /** True only when the warehouse exists and belongs to the given store. */
    boolean warehouseBelongsToStore(UUID warehouseId, UUID storeId);

    /** Maps each existing SKU (upper-case) to its product id; unknown SKUs are absent. */
    Map<String, UUID> findProductIdsBySku(Collection<String> skus);

    /** Active products among {@code skus} with sellable stock (> 0) in the warehouse. */
    List<VerifiedProduct> findSellableProducts(Collection<String> skus, UUID warehouseId);

    /**
     * Authoritative catalog fallback for warehouse-scoped rule suggestions when static SKU rules
     * have no active stock in the current store/warehouse.
     */
    default List<VerifiedProduct> findFallbackSellableProducts(
            Collection<String> excludedSkus, UUID warehouseId, int limit) {
        return List.of();
    }

    /**
     * Context for a live (catalog-aware) model: cart products with name/category, and up to {@code maxOptions}
     * active products that have stock in the warehouse and are not in the cart. No price, stock count or customer.
     */
    default CatalogContext findCatalogContext(Collection<String> cartSkus, UUID warehouseId, int maxOptions) {
        return new CatalogContext(List.of(), List.of());
    }

    record CatalogContext(List<CatalogEntry> cart, List<CatalogEntry> options) {
        public CatalogContext {
            cart = List.copyOf(cart);
            options = List.copyOf(options);
        }
    }

    record CatalogEntry(String sku, String name, String categoryName) {
    }

    record VerifiedProduct(
            UUID productId,
            String sku,
            String name,
            BigDecimal listPrice,
            long availableQuantity,
            String categoryName) {
    }
}
