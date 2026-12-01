package com.smartelectronicsupermarket.inventory.receipt.data;

import java.util.UUID;

public record GoodsReceiptItemRecord(
        UUID receiptItemId,
        UUID receiptId,
        UUID productId,
        String sku,
        String productName,
        int expectedQty,
        int receivedQty,
        int remainingQty) {
}
