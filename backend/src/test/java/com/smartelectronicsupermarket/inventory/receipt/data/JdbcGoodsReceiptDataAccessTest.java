package com.smartelectronicsupermarket.inventory.receipt.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcGoodsReceiptDataAccessTest {

    @Test
    void queryJoinsRealTablesComputesRemainingCountAndChecksReceivePermission() {
        String sql = JdbcGoodsReceiptDataAccess.LIST_RECEIPTS_WITH_ITEMS_SQL
                .replaceAll("\\s+", " ")
                .toLowerCase();

        assertTrue(sql.contains("from sasms.goods_receipts gr"));
        assertTrue(sql.contains("join sasms.warehouses w on w.id = gr.warehouse_id"));
        assertTrue(sql.contains("join sasms.purchase_orders po on po.id = gr.purchase_order_id"));
        assertTrue(sql.contains("join sasms.suppliers sup on sup.id = po.supplier_id"));
        assertTrue(sql.contains("sasms.has_permission(cast(? as uuid), 'inventory.receive', w.store_id) = true"));
        assertTrue(sql.contains("from sasms.devices d"));
        assertTrue(sql.contains("greatest(0, coalesce(gri.quantity, 0) - coalesce(rc.received_qty, 0)) as remaining_qty"));
        assertFalse(sql.contains("insert"));
        assertFalse(sql.contains("update"));
        assertFalse(sql.contains("select *"));
    }

    @Test
    void extractsGroupedReceiptsAndSkipsMissingActorBeforeDatabase() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        JdbcGoodsReceiptDataAccess dataAccess = new JdbcGoodsReceiptDataAccess(jdbcTemplate);
        assertThrows(IllegalArgumentException.class, () -> dataAccess.listReceipts(null, null, "OPEN", 50, 0));
        assertThrows(IllegalArgumentException.class, () -> dataAccess.findWarehouseStoreId(null));
        assertThrows(IllegalArgumentException.class, () -> dataAccess.hasAnyReceiveScope(null));
        verifyNoInteractions(jdbcTemplate);

        UUID receiptId = UUID.fromString("00000000-0000-4000-8000-000000000060");
        UUID warehouseId = UUID.fromString("00000000-0000-4000-8000-000000000011");
        UUID storeId = UUID.fromString("00000000-0000-4000-8000-000000000010");
        UUID item1 = UUID.fromString("00000000-0000-4000-8000-000000000061");
        UUID item2 = UUID.fromString("00000000-0000-4000-8000-000000000062");
        UUID prod1 = UUID.fromString("00000000-0000-4000-8000-000000000030");
        UUID prod2 = UUID.fromString("00000000-0000-4000-8000-000000000031");
        OffsetDateTime receivedAt = OffsetDateTime.parse("2026-11-22T09:47:41+00:00");

        ResultSet rs = mock(ResultSet.class);
        when(rs.next()).thenReturn(true, true, false);
        when(rs.getObject("receipt_id", UUID.class)).thenReturn(receiptId, receiptId);
        when(rs.getString("code")).thenReturn("DEMO-GR-001", "DEMO-GR-001");
        when(rs.getString("status")).thenReturn("OPEN", "OPEN");
        when(rs.getObject("warehouse_id", UUID.class)).thenReturn(warehouseId, warehouseId);
        when(rs.getString("warehouse_code")).thenReturn("DEMO-HN-KHO", "DEMO-HN-KHO");
        when(rs.getString("warehouse_name")).thenReturn("Kho DEMO", "Kho DEMO");
        when(rs.getObject("store_id", UUID.class)).thenReturn(storeId, storeId);
        when(rs.getString("po_code")).thenReturn("DEMO-PO-001", "DEMO-PO-001");
        when(rs.getString("supplier_name")).thenReturn("Nhà cung cấp mô phỏng", "Nhà cung cấp mô phỏng");
        when(rs.getObject("received_at", OffsetDateTime.class)).thenReturn(receivedAt, receivedAt);
        when(rs.getObject("receipt_item_id", UUID.class)).thenReturn(item1, item2);
        when(rs.getObject("product_id", UUID.class)).thenReturn(prod1, prod2);
        when(rs.getString("sku")).thenReturn("DEMO-TV-55", "DEMO-HDMI");
        when(rs.getString("product_name")).thenReturn("Tivi DEMO 55 inch", "Cáp HDMI DEMO");
        when(rs.getInt("expected_qty")).thenReturn(100005, 100);
        when(rs.getInt("received_qty")).thenReturn(3, 5);
        when(rs.getInt("remaining_qty")).thenReturn(100002, 95);

        List<GoodsReceiptRecord> records = JdbcGoodsReceiptDataAccess.extractReceipts(rs);
        assertEquals(1, records.size());
        assertEquals(2, records.getFirst().items().size());
        assertEquals(100002, records.getFirst().items().get(0).remainingQty());
        assertEquals("DEMO-HDMI", records.getFirst().items().get(1).sku());
    }
}
