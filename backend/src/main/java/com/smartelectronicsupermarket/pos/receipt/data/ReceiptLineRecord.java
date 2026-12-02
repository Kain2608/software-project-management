package com.smartelectronicsupermarket.pos.receipt.data;

import java.math.BigDecimal;
import java.util.UUID;

public record ReceiptLineRecord(
        UUID productId,
        UUID deviceId,
        String serial,
        UUID qrToken,
        BigDecimal unitPrice,
        String sku,
        String productName) {

    public ReceiptLineRecord(UUID productId, UUID deviceId, String serial, BigDecimal unitPrice) {
        this(productId, deviceId, serial, null, unitPrice, null, null);
    }
}
