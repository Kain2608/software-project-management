package com.smartelectronicsupermarket.inventory.receipt.data;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GoodsReceiptDataAccess {

    Optional<UUID> findWarehouseStoreId(UUID warehouseId);

    boolean hasAnyReceiveScope(UUID actorId);

    List<GoodsReceiptRecord> listReceipts(
            UUID actorId,
            UUID warehouseId,
            String statusFilter,
            int limit,
            int offset);
}
