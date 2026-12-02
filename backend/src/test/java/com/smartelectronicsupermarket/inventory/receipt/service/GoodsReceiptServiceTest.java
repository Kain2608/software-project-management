package com.smartelectronicsupermarket.inventory.receipt.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptDataAccess;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptRecord;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class GoodsReceiptServiceTest {

    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000901");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID WAREHOUSE_ID = UUID.fromString("00000000-0000-4000-8000-000000000011");

    private GoodsReceiptDataAccess dataAccess;
    private PermissionChecker permissionChecker;
    private GoodsReceiptService service;

    @BeforeEach
    void setUp() {
        dataAccess = mock(GoodsReceiptDataAccess.class);
        permissionChecker = mock(PermissionChecker.class);
        service = new GoodsReceiptService(dataAccess, permissionChecker);
    }

    @Test
    void authorizesRequestedWarehouseStoreScopeWithInventoryReceive() {
        GoodsReceiptRecord receipt = new GoodsReceiptRecord(
                UUID.randomUUID(), "DEMO-GR-001", "OPEN", WAREHOUSE_ID,
                "DEMO-HN-KHO", "Kho DEMO", STORE_ID, "DEMO-PO-001",
                "Nhà cung cấp mô phỏng", OffsetDateTime.now(), List.of());
        when(dataAccess.findWarehouseStoreId(WAREHOUSE_ID)).thenReturn(Optional.of(STORE_ID));
        when(permissionChecker.hasPermission(ACTOR_ID, "inventory.receive", STORE_ID)).thenReturn(true);
        when(dataAccess.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 50, 0)).thenReturn(List.of(receipt));

        assertEquals(List.of(receipt), service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "open", 50, 0));

        when(permissionChecker.hasPermission(ACTOR_ID, "inventory.receive", STORE_ID)).thenReturn(false);
        assertThrows(AccessDeniedException.class,
                () -> service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 50, 0));
    }

    @Test
    void concealsUnknownWarehouseAndDeniesActorsWithoutAnyReceiveScope() {
        UUID unknownWarehouse = UUID.randomUUID();
        when(dataAccess.findWarehouseStoreId(unknownWarehouse)).thenReturn(Optional.empty());
        assertThrows(AccessDeniedException.class,
                () -> service.listReceipts(ACTOR_ID, unknownWarehouse, "OPEN", 50, 0));

        when(dataAccess.hasAnyReceiveScope(ACTOR_ID)).thenReturn(false);
        assertThrows(AccessDeniedException.class,
                () -> service.listReceipts(ACTOR_ID, null, "ALL", 50, 0));

        verify(dataAccess).findWarehouseStoreId(unknownWarehouse);
        verify(dataAccess).hasAnyReceiveScope(ACTOR_ID);
        verifyNoMoreInteractions(dataAccess);
    }

    @Test
    void validatesPaginationAndStatusArguments() {
        assertThrows(IllegalArgumentException.class, () -> service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "INVALID", 50, 0));
        assertThrows(IllegalArgumentException.class, () -> service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 101, 0));
        assertThrows(IllegalArgumentException.class, () -> service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 20, -1));
    }
}
