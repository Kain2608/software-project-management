package com.smartelectronicsupermarket.inventory.receipt.data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record GoodsReceiptRecord(
        UUID receiptId,
        String code,
        String status,
        UUID warehouseId,
        String warehouseCode,
        String warehouseName,
        UUID storeId,
        String poCode,
        String supplierName,
        OffsetDateTime receivedAt,
        List<GoodsReceiptItemRecord> items) {
}
