package com.smartelectronicsupermarket.order.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.order.dto.CustomerLookupResponse;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderDeliveryDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderDeviceDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderInvoiceDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderLineItemDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderPaymentDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderTimelineEvent;
import com.smartelectronicsupermarket.order.dto.OrderSummaryResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcOrderManagementDataAccess implements OrderManagementDataAccess {

    private static final String HAS_ANY_STORE_SALES_READ_SQL = """
            SELECT EXISTS(
                SELECT 1
                FROM sasms.stores s
                WHERE s.is_active = TRUE
                  AND sasms.has_permission(CAST(? AS uuid), 'sales.read', s.id) = TRUE
            )
            """;

    private static final String FIND_CUSTOMERS_SQL = """
            SELECT c.id, c.code, c.full_name, c.phone, c.address
            FROM sasms.customers c
            WHERE EXISTS (
                SELECT 1 FROM sasms.sales_orders o
                WHERE o.customer_id = c.id
                  AND (CAST(? AS uuid) IS NULL OR o.store_id = CAST(? AS uuid))
                  AND sasms.has_permission(CAST(? AS uuid), 'sales.read', o.store_id)
            )
              AND (CAST(? AS text) IS NULL
                   OR c.code ILIKE ('%' || CAST(? AS text) || '%')
                   OR c.full_name ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.phone, '') ILIKE ('%' || CAST(? AS text) || '%'))
            ORDER BY c.full_name ASC, c.id ASC
            LIMIT ?
            """;

    private static final String FIND_ORDER_STORE_ID_SQL = """
            SELECT store_id
            FROM sasms.sales_orders
            WHERE id = CAST(? AS uuid)
            """;

    private static final String ORDER_SUMMARY_SELECT = """
            SELECT
                so.id,
                so.code,
                so.store_id,
                s.code AS store_code,
                so.warehouse_id,
                w.code AS warehouse_code,
                so.customer_id,
                c.code AS customer_code,
                c.full_name AS customer_name,
                c.phone AS customer_phone,
                so.channel,
                so.status,
                so.total_amount,
                so.created_at,
                (to_jsonb(so) ->> 'hold_expires_at')::timestamptz AS hold_expires_at,
                so.paid_at,
                lp.status AS latest_payment_status,
                lp.method AS latest_payment_method,
                ld.status AS delivery_status,
                COALESCE(req.requires_installation, FALSE) AS requires_installation
            FROM sasms.sales_orders so
            JOIN sasms.stores s ON s.id = so.store_id
            JOIN sasms.warehouses w ON w.id = so.warehouse_id
            LEFT JOIN sasms.customers c ON c.id = so.customer_id
            LEFT JOIN LATERAL (
                SELECT p.status, p.method
                FROM sasms.payments p
                WHERE p.order_id = so.id
                ORDER BY p.created_at DESC, p.id DESC
                LIMIT 1
            ) lp ON TRUE
            LEFT JOIN LATERAL (
                SELECT d.status
                FROM sasms.deliveries d
                WHERE d.order_id = so.id
                ORDER BY d.scheduled_at DESC NULLS LAST, d.id DESC
                LIMIT 1
            ) ld ON TRUE
            LEFT JOIN LATERAL (
                SELECT BOOL_OR(COALESCE((to_jsonb(i) ->> 'requires_installation')::boolean, TRUE)) AS requires_installation
                FROM sasms.sales_order_items i
                WHERE i.order_id = so.id
            ) req ON TRUE
            """;

    private static final String LIST_ORDERS_SQL = ORDER_SUMMARY_SELECT + """
            WHERE sasms.has_permission(CAST(? AS uuid), 'sales.read', so.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR so.store_id = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL OR so.channel = CAST(? AS text))
              AND (CAST(? AS text) IS NULL OR so.status = CAST(? AS text))
              AND (CAST(? AS text) IS NULL
                   OR so.code ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.full_name, '') ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.code, '') ILIKE ('%' || CAST(? AS text) || '%'))
            ORDER BY so.created_at DESC, so.id DESC
            LIMIT ? OFFSET ?
            """;

    private static final String COUNT_ORDERS_SQL = """
            SELECT COUNT(*)
            FROM sasms.sales_orders so
            LEFT JOIN sasms.customers c ON c.id = so.customer_id
            WHERE sasms.has_permission(CAST(? AS uuid), 'sales.read', so.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR so.store_id = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL OR so.channel = CAST(? AS text))
              AND (CAST(? AS text) IS NULL OR so.status = CAST(? AS text))
              AND (CAST(? AS text) IS NULL
                   OR so.code ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.full_name, '') ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.code, '') ILIKE ('%' || CAST(? AS text) || '%'))
            """;

    private static final String FIND_ORDER_SUMMARY_SQL = ORDER_SUMMARY_SELECT + """
            WHERE so.id = CAST(? AS uuid)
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

    private static final String FIND_ORDER_DEVICES_SQL = """
            SELECT
                od.device_id,
                od.order_item_id,
                od.product_id,
                p.sku,
                d.serial,
                d.imei,
                d.status AS device_status,
                od.active
            FROM sasms.order_devices od
            JOIN sasms.devices d ON d.id = od.device_id
            JOIN sasms.products p ON p.id = od.product_id
            WHERE od.order_id = CAST(? AS uuid)
            ORDER BY od.active DESC, d.serial ASC, od.device_id ASC
            """;

    private static final String FIND_ORDER_PAYMENTS_SQL = """
            SELECT id, method, status, amount, provider_reference, created_at, captured_at
            FROM sasms.payments
            WHERE order_id = CAST(? AS uuid)
            ORDER BY created_at DESC, id DESC
            """;

    private static final String FIND_ORDER_DELIVERIES_SQL = """
            SELECT
                d.id,
                d.status,
                d.address_snapshot,
                d.scheduled_at,
                (to_jsonb(d) ->> 'scheduled_end_at')::timestamptz AS scheduled_end_at,
                d.delivered_at,
                ta.technician_id,
                u.full_name AS technician_name,
                ta.status AS assignment_status,
                (to_jsonb(ta) ->> 'result_reference') AS result_reference
            FROM sasms.deliveries d
            LEFT JOIN sasms.technician_assignments ta ON ta.delivery_id = d.id
            LEFT JOIN sasms.users u ON u.id = ta.technician_id
            WHERE d.order_id = CAST(? AS uuid)
            ORDER BY d.scheduled_at DESC NULLS LAST, d.id DESC
            """;

    private static final String FIND_ORDER_INVOICE_SQL = """
            SELECT id, number, amount, status, issued_at
            FROM sasms.invoices
            WHERE order_id = CAST(? AS uuid)
            ORDER BY id DESC
            LIMIT 1
            """;

    private static final String FIND_ORDER_TIMELINE_SQL = """
            SELECT id, source, event_type, status, occurred_at, actor_name
            FROM (
                SELECT
                    a.id,
                    'AUDIT' AS source,
                    a.action AS event_type,
                    'RECORDED' AS status,
                    a.created_at AS occurred_at,
                    u.full_name AS actor_name
                FROM sasms.audit_logs a
                LEFT JOIN sasms.users u ON u.id = a.actor_id
                WHERE a.entity_type = 'sales_order'
                  AND a.entity_id = CAST(? AS uuid)
                UNION ALL
                SELECT
                    o.id,
                    'OUTBOX' AS source,
                    o.event_type,
                    COALESCE(to_jsonb(o) ->> 'notification_status', CASE WHEN o.published_at IS NOT NULL THEN 'PUBLISHED' ELSE 'PENDING' END) AS status,
                    o.created_at AS occurred_at,
                    NULL::text AS actor_name
                FROM sasms.outbox_events o
                WHERE o.aggregate_type = 'sales_order'
                  AND o.aggregate_id = CAST(? AS uuid)
            ) events
            ORDER BY occurred_at DESC, id DESC
            """;

    private static final String CANCEL_ORDER_SQL = """
            SELECT sasms.cancel_order(CAST(? AS uuid), CAST(? AS uuid))
            """;

    private static final String EXPIRE_ORDER_SQL = """
            SELECT sasms.expire_order_reservation(CAST(? AS uuid), CAST(? AS uuid))
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrderManagementDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean hasAnyStoreSalesRead(UUID actorId) {
        Boolean allowed = jdbcTemplate.queryForObject(HAS_ANY_STORE_SALES_READ_SQL, Boolean.class, actorId);
        return Boolean.TRUE.equals(allowed);
    }

    @Override
    public List<CustomerLookupResponse> findCustomers(UUID actorId, UUID storeId, String query, int limit) {
        return jdbcTemplate.query(
                FIND_CUSTOMERS_SQL,
                (rs, rowNum) -> new CustomerLookupResponse(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("full_name"),
                        SensitiveValueMasker.maskPhone(rs.getString("phone")),
                        rs.getString("address")),
                storeId, storeId, actorId, query, query, query, query, limit);
    }

    @Override
    public Optional<UUID> findOrderStoreId(UUID orderId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(FIND_ORDER_STORE_ID_SQL, UUID.class, orderId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<OrderSummaryResponse> listOrders(
            UUID actorId,
            UUID storeId,
            String channel,
            String status,
            String query,
            int limit,
            int offset) {
        return jdbcTemplate.query(
                LIST_ORDERS_SQL,
                (rs, rowNum) -> mapSummary(rs),
                actorId,
                storeId, storeId,
                channel, channel,
                status, status,
                query, query, query, query,
                limit, offset);
    }

    @Override
    public long countOrders(UUID actorId, UUID storeId, String channel, String status, String query) {
        Long count = jdbcTemplate.queryForObject(
                COUNT_ORDERS_SQL,
                Long.class,
                actorId,
                storeId, storeId,
                channel, channel,
                status, status,
                query, query, query, query);
        return count == null ? 0L : count;
    }

    @Override
    public Optional<OrderSummaryResponse> findOrderSummary(UUID orderId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_ORDER_SUMMARY_SQL,
                    (rs, rowNum) -> mapSummary(rs),
                    orderId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<OrderLineItemDetail> findOrderItems(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_ITEMS_SQL,
                (rs, rowNum) -> new OrderLineItemDetail(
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
    public List<OrderDeviceDetail> findOrderDevices(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_DEVICES_SQL,
                (rs, rowNum) -> new OrderDeviceDetail(
                        rs.getObject("device_id", UUID.class),
                        rs.getObject("order_item_id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("sku"),
                        SensitiveValueMasker.maskSerial(rs.getString("serial")),
                        SensitiveValueMasker.maskImei(rs.getString("imei")),
                        rs.getString("device_status"),
                        rs.getBoolean("active")),
                orderId);
    }

    @Override
    public List<OrderPaymentDetail> findOrderPayments(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_PAYMENTS_SQL,
                (rs, rowNum) -> new OrderPaymentDetail(
                        rs.getObject("id", UUID.class),
                        rs.getString("method"),
                        rs.getString("status"),
                        rs.getBigDecimal("amount"),
                        rs.getString("provider_reference"),
                        instant(rs.getTimestamp("created_at")),
                        instant(rs.getTimestamp("captured_at"))),
                orderId);
    }

    @Override
    public List<OrderDeliveryDetail> findOrderDeliveries(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_DELIVERIES_SQL,
                (rs, rowNum) -> new OrderDeliveryDetail(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        rs.getString("address_snapshot"),
                        instant(rs.getTimestamp("scheduled_at")),
                        instant(rs.getTimestamp("scheduled_end_at")),
                        instant(rs.getTimestamp("delivered_at")),
                        rs.getObject("technician_id", UUID.class),
                        rs.getString("technician_name"),
                        rs.getString("assignment_status"),
                        rs.getString("result_reference")),
                orderId);
    }

    @Override
    public Optional<OrderInvoiceDetail> findOrderInvoice(UUID orderId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_ORDER_INVOICE_SQL,
                    (rs, rowNum) -> new OrderInvoiceDetail(
                            rs.getObject("id", UUID.class),
                            rs.getString("number"),
                            rs.getBigDecimal("amount"),
                            rs.getString("status"),
                            instant(rs.getTimestamp("issued_at"))),
                    orderId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<OrderTimelineEvent> findOrderTimeline(UUID orderId) {
        return jdbcTemplate.query(
                FIND_ORDER_TIMELINE_SQL,
                (rs, rowNum) -> new OrderTimelineEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("source"),
                        rs.getString("event_type"),
                        rs.getString("status"),
                        instant(rs.getTimestamp("occurred_at")),
                        rs.getString("actor_name")),
                orderId, orderId);
    }

    @Override
    public void cancelOrder(UUID orderId, UUID actorId) {
        jdbcTemplate.execute((java.sql.Connection con) -> {
            try (var ps = con.prepareStatement(CANCEL_ORDER_SQL)) {
                ps.setObject(1, orderId);
                ps.setObject(2, actorId);
                ps.execute();
            }
            return null;
        });
    }

    @Override
    public boolean expireOrderReservation(UUID orderId, UUID actorId) {
        Boolean expired = jdbcTemplate.queryForObject(EXPIRE_ORDER_SQL, Boolean.class, orderId, actorId);
        return Boolean.TRUE.equals(expired);
    }

    private static OrderSummaryResponse mapSummary(ResultSet rs) throws SQLException {
        return new OrderSummaryResponse(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getObject("store_id", UUID.class),
                rs.getString("store_code"),
                rs.getObject("warehouse_id", UUID.class),
                rs.getString("warehouse_code"),
                rs.getObject("customer_id", UUID.class),
                rs.getString("customer_code"),
                rs.getString("customer_name"),
                SensitiveValueMasker.maskPhone(rs.getString("customer_phone")),
                rs.getString("channel"),
                rs.getString("status"),
                rs.getBigDecimal("total_amount"),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("hold_expires_at")),
                instant(rs.getTimestamp("paid_at")),
                rs.getString("latest_payment_status"),
                rs.getString("latest_payment_method"),
                rs.getString("delivery_status"),
                rs.getBoolean("requires_installation"));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
