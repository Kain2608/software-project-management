package com.smartelectronicsupermarket.inventory.receipt.controller;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptRecord;
import com.smartelectronicsupermarket.inventory.receipt.dto.GoodsReceiptItemResponse;
import com.smartelectronicsupermarket.inventory.receipt.dto.GoodsReceiptListResponse;
import com.smartelectronicsupermarket.inventory.receipt.dto.GoodsReceiptResponse;
import com.smartelectronicsupermarket.inventory.receipt.service.GoodsReceiptService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Exposes read-only goods receipts and per-item received progress under RBAC. */
@RestController
@RequestMapping("/api/v1/inventory/receipts")
public class GoodsReceiptController {

    private final GoodsReceiptService service;

    public GoodsReceiptController(GoodsReceiptService service) {
        this.service = service;
    }

    @GetMapping
    public GoodsReceiptListResponse listReceipts(
            @RequestParam(name = "warehouse_id", required = false) UUID warehouseId,
            @RequestParam(required = false, defaultValue = "OPEN") String status,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        List<GoodsReceiptResponse> items = service
                .listReceipts(TrustedActorAccess.actorId(authentication), warehouseId, status, limit, offset)
                .stream()
                .map(GoodsReceiptController::toResponse)
                .toList();
        return new GoodsReceiptListResponse(items, items.size());
    }

    private static GoodsReceiptResponse toResponse(GoodsReceiptRecord record) {
        List<GoodsReceiptItemResponse> itemResponses = record.items().stream()
                .map(item -> new GoodsReceiptItemResponse(
                        item.receiptItemId(),
                        item.productId(),
                        item.sku(),
                        item.productName(),
                        item.expectedQty(),
                        item.receivedQty(),
                        item.remainingQty()))
                .toList();
        return new GoodsReceiptResponse(
                record.receiptId(),
                record.code(),
                record.status(),
                record.warehouseId(),
                record.warehouseCode(),
                record.warehouseName(),
                record.storeId(),
                record.poCode(),
                record.supplierName(),
                record.receivedAt(),
                itemResponses);
    }
}
