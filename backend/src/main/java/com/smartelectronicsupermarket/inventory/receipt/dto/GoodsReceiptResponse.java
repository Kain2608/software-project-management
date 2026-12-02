package com.smartelectronicsupermarket.inventory.receipt.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GoodsReceiptResponse(
        @JsonProperty("receipt_id") UUID receiptId,
        String code,
        String status,
        @JsonProperty("warehouse_id") UUID warehouseId,
        @JsonProperty("warehouse_code") String warehouseCode,
        @JsonProperty("warehouse_name") String warehouseName,
        @JsonProperty("store_id") UUID storeId,
        @JsonProperty("po_code") String poCode,
        @JsonProperty("supplier_name") String supplierName,
        @JsonProperty("received_at") OffsetDateTime receivedAt,
        List<GoodsReceiptItemResponse> items) {
}
