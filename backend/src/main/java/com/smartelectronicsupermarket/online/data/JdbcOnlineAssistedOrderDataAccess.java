package com.smartelectronicsupermarket.online.data;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse.AllocatedDevice;
import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse.LineItem;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcOnlineAssistedOrderDataAccess implements OnlineAssistedOrderDataAccess {

    private static final String WAREHOUSE_IN_STORE_SQL = """
            SELECT EXISTS(
                SELECT 1
                FROM sasms.warehouses w
                JOIN sasms.stores s ON s.id = w.store_id
                WHERE w.id = CAST(? AS uuid)
                  AND w.store_id = CAST(? AS uuid)
                  AND s.is_active = TRUE
            )
            """;

    private static final String FIND_CUSTOMER_SQL = """
            SELECT c.id, c.full_name, c.phone
            FROM sasms.customers c
            WHERE c.id = CAST(? AS uuid)
              AND EXISTS (SELECT 1 FROM sasms.sales_orders o
                          WHERE o.customer_id = c.id AND o.store_id = CAST(? AS uuid))
            """;

    private static final String FIND_PRODUCT_SQL = """
            SELECT id, sku, name, list_price, is_active
            FROM sasms.products
            WHERE id = CAST(? AS uuid)
            """;

    private static final String ORDER_HEADER_SELECT = """
            SELECT
                so.id,
                so.code,
                so.idempotency_key,
                so.store_id,
                so.warehouse_id,
                so.customer_id,
                c.full_name AS customer_name,
                c.phone AS customer_phone,
                so.channel,
                so.status,
                so.total_amount,
                so.created_by,
                (to_jsonb(so) ->> 'hold_expires_at')::timestamptz AS hold_expires_at,
                so.created_at
            FROM sasms.sales_orders so
            LEFT JOIN sasms.customers c ON c.id = so.customer_id
            """;

    private static final String FIND_ORDER_BY_IDEMPOTENCY_SQL = ORDER_HEADER_SELECT + """
            WHERE so.idempotency_key = CAST(? AS uuid)
            """;

    private static final String FIND_ORDER_BY_ID_SQL = ORDER_HEADER_SELECT + """
            WHERE so.id = CAST(? AS uuid)
            """;

    private static final String LOCK_BY_IDEMPOTENCY_SQL = """
            SELECT pg_advisory_xact_lock(hashtext('online_order_' || ?))
            """;

    private static final String LOCK_ORDER_PAYMENT_SQL = """
            SELECT pg_advisory_xact_lock(hashtext('online_payment_' || ?))
            """;

    private static final String INSERT_ONLINE_ORDER_SQL = """
            INSERT INTO sasms.sales_orders (
                id, code, idempotency_key, store_id, warehouse_id, customer_id, channel, created_by
            ) VALUES (
                CAST(? AS uuid), CAST(? AS text), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), 'ONLINE', CAST(? AS uuid)
            )
            """;

    private static final String INSERT_ORDER_ITEM_SQL = """
            INSERT INTO sasms.sales_order_items (
                id, order_id, product_id, quantity, unit_price
            ) VALUES (
                CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS integer), CAST(? AS numeric)
            )
            """;

    private static final String LOCK_ALLOCATION_SQL = """
            SELECT pg_advisory_xact_lock(hashtext('online_alloc_' || ? || '_' || ?))
            """;

    private static final String LOCK_AVAILABLE_DEVICES_SQL = """
            SELECT d.id
            FROM sasms.devices d
            WHERE d.warehouse_id = CAST(? AS uuid)
              AND d.product_id = CAST(? AS uuid)
              AND d.status = 'IN_STOCK'
              AND NOT EXISTS (
                  SELECT 1
                  FROM sasms.order_devices od
                  JOIN sasms.sales_orders so ON so.id = od.order_id
                  WHERE od.device_id = d.id
                    AND od.active
                    AND so.status = 'DRAFT'
                    AND COALESCE(
                        (to_jsonb(so) ->> 'hold_expires_at')::timestamptz,
                        so.created_at + CASE so.channel WHEN 'ONLINE' THEN interval '30 minutes' ELSE interval '10 minutes' END
                    ) > clock_timestamp()
              )
            ORDER BY d.received_at ASC, d.id ASC
            LIMIT ?
            """;

    private static final String INSERT_ORDER_DEVICE_SQL = """
            INSERT INTO sasms.order_devices (
                order_item_id, order_id, product_id, device_id, active
            ) VALUES (
                CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), TRUE
            )
            """;

    private static final String RESERVE_ORDER_SQL = """
            SELECT sasms.reserve_order(CAST(? AS uuid), CAST(? AS uuid))
            """;

    private static final String FIND_ORDER_ITEMS_SQL = """
            SELECT
                i.id,
                i.product_id,
                p.sku,
                p.name AS product_name,
                i.quantity,
                i.unit_price,
                i.line_total,
                COALESCE((to_jsonb(i) ->> 'requires_installation')::boolean, TRUE) AS requires_installation
            FROM sasms.sales_order_items i
            JOIN sasms.products p ON p.id = i.product_id
            WHERE i.order_id = CAST(? AS uuid)
            ORDER BY i.id ASC
            """;

    private static final String FIND_ALLOCATED_DEVICES_SQL = """
            SELECT
                od.device_id,
                od.product_id,
                p.sku,
                d.serial,
                d.status
            FROM sasms.order_devices od
            JOIN sasms.devices d ON d.id = od.device_id
            JOIN sasms.products p ON p.id = od.product_id
            WHERE od.order_id = CAST(? AS uuid)
              AND od.active = TRUE
            ORDER BY p.sku ASC, d.serial ASC, od.device_id ASC
            """;

    private static final String FIND_PAYMENT_BY_ID_SQL = """
            SELECT id, order_id, method, status, amount, provider_reference, created_at, captured_at
            FROM sasms.payments
            WHERE order_id = CAST(? AS uuid)
              AND id = CAST(? AS uuid)
            """;

    private static final String FIND_ORDER_PAYMENTS_SQL = """
            SELECT id, order_id, method, status, amount, provider_reference, created_at, captured_at
            FROM sasms.payments
            WHERE order_id = CAST(? AS uuid)
            ORDER BY created_at DESC, id DESC
            """;

    private static final String INSERT_PENDING_PAYMENT_SQL = """
            INSERT INTO sasms.payments (
                id, order_id, method, status, amount, provider_reference, confirmed_by, captured_at
            ) VALUES (
                CAST(? AS uuid), CAST(? AS uuid), CAST(? AS text), 'PENDING', CAST(? AS numeric), CAST(? AS text), NULL, NULL
            )
            """;

    private static final String MARK_PAYMENT_CAPTURED_SQL = """
            UPDATE sasms.payments
            SET status = 'CAPTURED',
                confirmed_by = CAST(? AS uuid),
                captured_at = clock_timestamp()
            WHERE id = CAST(? AS uuid)
              AND status = 'PENDING'
            """;

    private static final String MARK_PAYMENT_FAILED_SQL = """
            UPDATE sasms.payments
            SET status = 'FAILED'
            WHERE id = CAST(? AS uuid)
              AND status = 'PENDING'
            """;

    private static final String COMPLETE_SALE_SQL = """
            SELECT sasms.complete_sale(CAST(? AS uuid), CAST(? AS uuid))
            """;

    private static final String FIND_INVOICE_NUMBER_SQL = """
            SELECT number
            FROM sasms.invoices
            WHERE order_id = CAST(? AS uuid)
            ORDER BY id DESC
            LIMIT 1
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOnlineAssistedOrderDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean isWarehouseInActiveStore(UUID warehouseId, UUID storeId) {
        Boolean exists = jdbcTemplate.queryForObject(WAREHOUSE_IN_STORE_SQL, Boolean.class, warehouseId, storeId);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public Optional<CustomerIdentity> findCustomer(UUID customerId, UUID storeId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_CUSTOMER_SQL,
                    (rs, rowNum) -> new CustomerIdentity(
                            rs.getObject("id", UUID.class),
                            rs.getString("full_name"),
                            rs.getString("phone")),
                    customerId, storeId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<CatalogProductInfo> findProduct(UUID productId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_PRODUCT_SQL,
                    (rs, rowNum) -> new CatalogProductInfo(
                            rs.getObject("id", UUID.class),
                            rs.getString("sku"),
                            rs.getString("name"),
                            rs.getBigDecimal("list_price"),
                            rs.getBoolean("is_active")),
                    productId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<OnlineOrderHeader> findOrderByIdempotencyKey(UUID idempotencyKey) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_ORDER_BY_IDEMPOTENCY_SQL,
                    (rs, rowNum) -> mapHeader(rs),
                    idempotencyKey));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<OnlineOrderHeader> findOrderById(UUID orderId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_ORDER_BY_ID_SQL,
                    (rs, rowNum) -> mapHeader(rs),
                    orderId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void lockByIdempotencyKey(UUID idempotencyKey) {
        jdbcTemplate.queryForObject(LOCK_BY_IDEMPOTENCY_SQL, Object.class, idempotencyKey.toString());
    }

    @Override
    public void insertDraftOnlineOrder(
            UUID orderId,
            String orderCode,
            UUID idempotencyKey,
            UUID storeId,
            UUID warehouseId,
            UUID customerId,
            UUID actorId) {
        jdbcTemplate.update(
                INSERT_ONLINE_ORDER_SQL,
                orderId, orderCode, idempotencyKey, storeId, warehouseId, customerId, actorId);
    }

    @Override
    public void insertOrderItem(UUID itemId, UUID orderId, UUID productId, int quantity, BigDecimal unitPrice) {
        jdbcTemplate.update(INSERT_ORDER_ITEM_SQL, itemId, orderId, productId, quantity, unitPrice);
    }

    @Override
    public List<UUID> lockAvailableDeviceIds(UUID warehouseId, UUID productId, int quantity) {
        jdbcTemplate.queryForObject(LOCK_ALLOCATION_SQL, Object.class, warehouseId.toString(), productId.toString());
        return jdbcTemplate.query(
                LOCK_AVAILABLE_DEVICES_SQL,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                warehouseId, productId, quantity);
    }

    @Override
    public void insertOrderDevice(UUID orderItemId, UUID orderId, UUID productId, UUID deviceId) {
        jdbcTemplate.update(INSERT_ORDER_DEVICE_SQL, orderItemId, orderId, productId, deviceId);
    }

    @Override
    public void reserveOrder(UUID orderId, UUID actorId) {
        jdbcTemplate.queryForObject(RESERVE_ORDER_SQL, BigDecimal.class, orderId, actorId);
    }

    @Override
    public List<LineItem> findOrderItems(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_ITEMS_SQL,
                (rs, rowNum) -> new LineItem(
                        rs.getObject("id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("sku"),
                        rs.getString("product_name"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price"),
                        rs.getBigDecimal("line_total"),
                        rs.getBoolean("requires_installation")),
                orderId);
    }

    @Override
    public List<AllocatedDevice> findAllocatedDevices(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ALLOCATED_DEVICES_SQL,
                (rs, rowNum) -> new AllocatedDevice(
                        rs.getObject("device_id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("sku"),
                        SensitiveValueMasker.maskSerial(rs.getString("serial")),
                        rs.getString("status")),
                orderId);
    }

    @Override
    public void lockOrderPayment(UUID orderId) {
        jdbcTemplate.queryForObject(LOCK_ORDER_PAYMENT_SQL, Object.class, orderId.toString());
    }

    @Override
    public Optional<PaymentRecord> findPaymentById(UUID orderId, UUID paymentId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_PAYMENT_BY_ID_SQL,
                    (rs, rowNum) -> mapPayment(rs),
                    orderId, paymentId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<PaymentRecord> findOrderPayments(UUID orderId) {
        return jdbcTemplate.query(FIND_ORDER_PAYMENTS_SQL, (rs, rowNum) -> mapPayment(rs), orderId);
    }

    @Override
    public void insertPendingPayment(
            UUID paymentId,
            UUID orderId,
            String method,
            BigDecimal amount,
            String providerReference) {
        jdbcTemplate.update(INSERT_PENDING_PAYMENT_SQL, paymentId, orderId, method, amount, providerReference);
    }

    @Override
    public int markPaymentCaptured(UUID paymentId, UUID actorId) {
        return jdbcTemplate.update(MARK_PAYMENT_CAPTURED_SQL, actorId, paymentId);
    }

    @Override
    public int markPaymentFailed(UUID paymentId) {
        return jdbcTemplate.update(MARK_PAYMENT_FAILED_SQL, paymentId);
    }

    @Override
    public void completeSale(UUID orderId, UUID actorId) {
        jdbcTemplate.queryForObject(COMPLETE_SALE_SQL, UUID.class, orderId, actorId);
    }

    @Override
    public Optional<String> findInvoiceNumber(UUID orderId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(FIND_INVOICE_NUMBER_SQL, String.class, orderId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    private static OnlineOrderHeader mapHeader(ResultSet rs) throws SQLException {
        return new OnlineOrderHeader(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getObject("idempotency_key", UUID.class),
                rs.getObject("store_id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getString("customer_name"),
                rs.getString("customer_phone"),
                rs.getString("channel"),
                rs.getString("status"),
                rs.getBigDecimal("total_amount"),
                rs.getObject("created_by", UUID.class),
                instant(rs.getTimestamp("hold_expires_at")),
                instant(rs.getTimestamp("created_at")));
    }

    private static PaymentRecord mapPayment(ResultSet rs) throws SQLException {
        return new PaymentRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getString("method"),
                rs.getString("status"),
                rs.getBigDecimal("amount"),
                rs.getString("provider_reference"),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("captured_at")));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
