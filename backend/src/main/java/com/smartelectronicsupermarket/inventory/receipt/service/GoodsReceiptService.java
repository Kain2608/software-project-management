package com.smartelectronicsupermarket.inventory.receipt.service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptDataAccess;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptRecord;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** Enforces V005 inventory.receive permission and warehouse store boundaries before reading goods receipts. */
@Service
public class GoodsReceiptService {

    private static final int MAX_PAGE_SIZE = 100;

    private final GoodsReceiptDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public GoodsReceiptService(
            GoodsReceiptDataAccess dataAccess,
            PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    public List<GoodsReceiptRecord> listReceipts(
            UUID actorId,
            UUID warehouseId,
            String status,
            int limit,
            int offset) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative");
        }

        String normalizedStatus = normalizeStatusFilter(status);
        authorizeWarehouseScope(actorId, warehouseId);
        return dataAccess.listReceipts(actorId, warehouseId, normalizedStatus, limit, offset);
    }

    private void authorizeWarehouseScope(UUID actorId, UUID warehouseId) {
        if (warehouseId != null) {
            UUID storeId = dataAccess.findWarehouseStoreId(warehouseId)
                    .orElseThrow(() -> new AccessDeniedException(
                            "Required inventory.receive permission is missing for the requested warehouse"));
            if (!permissionChecker.hasPermission(actorId, "inventory.receive", storeId)) {
                throw new AccessDeniedException(
                        "Required inventory.receive permission is missing for the requested warehouse");
            }
            return;
        }
        if (!dataAccess.hasAnyReceiveScope(actorId)) {
            throw new AccessDeniedException("Required inventory.receive permission is missing");
        }
    }

    private static String normalizeStatusFilter(String status) {
        if (status == null || status.isBlank()) {
            return "OPEN";
        }
        String normalized = status.strip().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "OPEN", "CLOSED" -> normalized;
            case "ALL" -> null;
            default -> throw new IllegalArgumentException("status must be OPEN, CLOSED, or ALL");
        };
    }
}
