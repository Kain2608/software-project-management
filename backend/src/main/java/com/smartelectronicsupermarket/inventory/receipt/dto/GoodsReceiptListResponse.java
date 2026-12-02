package com.smartelectronicsupermarket.inventory.receipt.dto;

import java.util.List;

public record GoodsReceiptListResponse(
        List<GoodsReceiptResponse> items,
        int count) {
}
