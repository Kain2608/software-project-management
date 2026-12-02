package com.smartelectronicsupermarket.inventory.receipt.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only query layer for goods receipts and per-item received device counts. */
@Repository
public class JdbcGoodsReceiptDataAccess implements GoodsReceiptDataAccess {

    static final String FIND_WAREHOUSE_STORE_SQL = """
            SELECT w.store_id
            FROM sasms.warehouses w
            WHERE w.id = CAST(? AS uuid)
            """;

    static final String HAS_ANY_RECEIVE_SCOPE_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM sasms.stores s
                WHERE s.is_active
                  AND sasms.has_permission(CAST(? AS uuid), 'inventory.receive', s.id) = TRUE
            )
            """;

    static final String LIST_RECEIPTS_WITH_ITEMS_SQL = """
            WITH paged_receipts AS (
                SELECT gr.id AS receipt_id,
                       gr.code,
                       gr.status,
                       gr.warehouse_id,
                       w.code AS warehouse_code,
                       w.name AS warehouse_name,
                       w.store_id,
                       po.code AS po_code,
                       sup.name AS supplier_name,
                       gr.received_at
                FROM sasms.goods_receipts gr
                JOIN sasms.warehouses w ON w.id = gr.warehouse_id
                JOIN sasms.purchase_orders po ON po.id = gr.purchase_order_id
                JOIN sasms.suppliers sup ON sup.id = po.supplier_id
                WHERE sasms.has_permission(CAST(? AS uuid), 'inventory.receive', w.store_id) = TRUE
                  AND (CAST(? AS uuid) IS NULL OR gr.warehouse_id = CAST(? AS uuid))
                  AND (CAST(? AS text) IS NULL OR gr.status = CAST(? AS text))
                ORDER BY gr.received_at DESC, gr.id ASC
                LIMIT ? OFFSET ?
            ),
            received_counts AS (
                SELECT d.receipt_item_id, COUNT(*)::int AS received_qty
                FROM sasms.devices d
                JOIN sasms.goods_receipt_items gri_filter ON gri_filter.id = d.receipt_item_id
                JOIN paged_receipts pr_filter ON pr_filter.receipt_id = gri_filter.receipt_id
                GROUP BY d.receipt_item_id
            )
            SELECT pr.receipt_id,
                   pr.code,
                   pr.status,
                   pr.warehouse_id,
                   pr.warehouse_code,
                   pr.warehouse_name,
                   pr.store_id,
                   pr.po_code,
                   pr.supplier_name,
                   pr.received_at,
                   gri.id AS receipt_item_id,
                   gri.product_id,
                   p.sku,
                   p.name AS product_name,
                   gri.quantity AS expected_qty,
                   COALESCE(rc.received_qty, 0) AS received_qty,
                   GREATEST(0, COALESCE(gri.quantity, 0) - COALESCE(rc.received_qty, 0)) AS remaining_qty
            FROM paged_receipts pr
            LEFT JOIN sasms.goods_receipt_items gri ON gri.receipt_id = pr.receipt_id
            LEFT JOIN sasms.products p ON p.id = gri.product_id
            LEFT JOIN received_counts rc ON rc.receipt_item_id = gri.id
            ORDER BY pr.received_at DESC, pr.receipt_id ASC, p.sku ASC, gri.id ASC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcGoodsReceiptDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<UUID> findWarehouseStoreId(UUID warehouseId) {
        if (warehouseId == null) {
            throw new IllegalArgumentException("warehouseId is required");
        }
        List<UUID> matches = jdbcTemplate.query(
                FIND_WAREHOUSE_STORE_SQL,
                (rs, rowNum) -> rs.getObject("store_id", UUID.class),
                warehouseId);
        return matches.stream().findFirst();
    }

    @Override
    public boolean hasAnyReceiveScope(UUID actorId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        Boolean granted = jdbcTemplate.queryForObject(
                HAS_ANY_RECEIVE_SCOPE_SQL,
                Boolean.class,
                actorId);
        return Boolean.TRUE.equals(granted);
    }

    @Override
    public List<GoodsReceiptRecord> listReceipts(
            UUID actorId,
            UUID warehouseId,
            String statusFilter,
            int limit,
            int offset) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        List<GoodsReceiptRecord> receipts = jdbcTemplate.query(
                LIST_RECEIPTS_WITH_ITEMS_SQL,
                JdbcGoodsReceiptDataAccess::extractReceipts,
                actorId,
                warehouseId,
                warehouseId,
                statusFilter,
                statusFilter,
                limit,
                offset);
        return receipts == null ? List.of() : receipts;
    }

    static List<GoodsReceiptRecord> extractReceipts(ResultSet rs) throws SQLException {
        Map<UUID, ReceiptAccumulator> ordered = new LinkedHashMap<>();
        while (rs.next()) {
            UUID receiptId = rs.getObject("receipt_id", UUID.class);
            ReceiptAccumulator accumulator = ordered.get(receiptId);
            if (accumulator == null) {
                accumulator = new ReceiptAccumulator(
                        receiptId,
                        rs.getString("code"),
                        rs.getString("status"),
                        rs.getObject("warehouse_id", UUID.class),
                        rs.getString("warehouse_code"),
                        rs.getString("warehouse_name"),
                        rs.getObject("store_id", UUID.class),
                        rs.getString("po_code"),
                        rs.getString("supplier_name"),
                        rs.getObject("received_at", OffsetDateTime.class));
                ordered.put(receiptId, accumulator);
            }
            UUID receiptItemId = rs.getObject("receipt_item_id", UUID.class);
            if (receiptItemId != null) {
                accumulator.items.add(new GoodsReceiptItemRecord(
                        receiptItemId,
                        receiptId,
                        rs.getObject("product_id", UUID.class),
                        rs.getString("sku"),
                        rs.getString("product_name"),
                        rs.getInt("expected_qty"),
                        rs.getInt("received_qty"),
                        rs.getInt("remaining_qty")));
            }
        }
        return ordered.values().stream()
                .map(acc -> new GoodsReceiptRecord(
                        acc.receiptId,
                        acc.code,
                        acc.status,
                        acc.warehouseId,
                        acc.warehouseCode,
                        acc.warehouseName,
                        acc.storeId,
                        acc.poCode,
                        acc.supplierName,
                        acc.receivedAt,
                        List.copyOf(acc.items)))
                .toList();
    }

    private static final class ReceiptAccumulator {
        final UUID receiptId;
        final String code;
        final String status;
        final UUID warehouseId;
        final String warehouseCode;
        final String warehouseName;
        final UUID storeId;
        final String poCode;
        final String supplierName;
        final OffsetDateTime receivedAt;
        final List<GoodsReceiptItemRecord> items = new ArrayList<>();

        ReceiptAccumulator(
                UUID receiptId,
                String code,
                String status,
                UUID warehouseId,
                String warehouseCode,
                String warehouseName,
                UUID storeId,
                String poCode,
                String supplierName,
                OffsetDateTime receivedAt) {
            this.receiptId = receiptId;
            this.code = code;
            this.status = status;
            this.warehouseId = warehouseId;
            this.warehouseCode = warehouseCode;
            this.warehouseName = warehouseName;
            this.storeId = storeId;
            this.poCode = poCode;
            this.supplierName = supplierName;
            this.receivedAt = receivedAt;
        }
    }
}
