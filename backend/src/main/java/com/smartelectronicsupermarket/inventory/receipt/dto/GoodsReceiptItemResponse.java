package com.smartelectronicsupermarket.inventory.receipt.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GoodsReceiptItemResponse(
        @JsonProperty("receipt_item_id") UUID receiptItemId,
        @JsonProperty("product_id") UUID productId,
        String sku,
        @JsonProperty("product_name") String productName,
        @JsonProperty("expected_qty") int expectedQty,
        @JsonProperty("received_qty") int receivedQty,
        @JsonProperty("remaining_qty") int remainingQty) {
}
