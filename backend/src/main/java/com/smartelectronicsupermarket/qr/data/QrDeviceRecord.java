package com.smartelectronicsupermarket.qr.data;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record QrDeviceRecord(
        UUID deviceId,
        UUID productId,
        UUID warehouseId,
        String status,
        String warrantyStatus,
        LocalDate warrantyStartsOn,
        LocalDate warrantyEndsOn,
        String policyName,
        String productName,
        String sku,
        Integer warrantyMonths,
        Boolean requiresInstallation,
        Instant soldAt) {

    public QrDeviceRecord(UUID deviceId, UUID productId, UUID warehouseId, String status) {
        this(deviceId, productId, warehouseId, status, null, null, null, null, null, null, null, null, null);
    }

    public QrDeviceRecord(
            UUID deviceId,
            UUID productId,
            UUID warehouseId,
            String status,
            String warrantyStatus,
            LocalDate warrantyStartsOn,
            LocalDate warrantyEndsOn,
            String policyName) {
        this(deviceId, productId, warehouseId, status, warrantyStatus, warrantyStartsOn, warrantyEndsOn, policyName,
                null, null, null, null, null);
    }
}
