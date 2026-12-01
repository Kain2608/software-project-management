package com.smartelectronicsupermarket.logistics.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse.DeliveryAuditEvent;
import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse.DeliveryDeviceItem;
import com.smartelectronicsupermarket.logistics.dto.DeliverySummaryResponse;
import com.smartelectronicsupermarket.logistics.dto.PendingDeliveryOrderResponse;
import com.smartelectronicsupermarket.logistics.dto.TechnicianOptionResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcLogisticsDispatchDataAccess implements LogisticsDispatchDataAccess {

    private static final String HAS_ANY_STORE_PERMISSION_SQL = """
            SELECT EXISTS(
                SELECT 1
                FROM sasms.stores s
                WHERE s.is_active = TRUE
                  AND sasms.has_permission(CAST(? AS uuid), CAST(? AS text), s.id) = TRUE
            )
            """;

    private static final String FIND_DELIVERY_ACCESS_CONTEXT_SQL = """
            SELECT o.store_id, ta.technician_id
            FROM sasms.deliveries d
            JOIN sasms.sales_orders o ON o.id = d.order_id
            JOIN sasms.technician_assignments ta ON ta.delivery_id = d.id
            WHERE d.id = CAST(? AS uuid)
            """;

    private static final String FIND_PENDING_ORDERS_SQL = """
            SELECT
                so.id AS order_id,
                so.code AS order_code,
                so.store_id,
                so.channel,
                so.total_amount,
                so.paid_at,
                so.customer_id,
                COALESCE(to_jsonb(so)->'storefront_shipping'->>'recipient', c.full_name) AS customer_name,
                COALESCE(to_jsonb(so)->'storefront_shipping'->>'phone', c.phone) AS customer_phone,
                COALESCE(to_jsonb(so)->'storefront_shipping'->>'address', c.address) AS customer_address,
                COALESCE(req.requires_installation, TRUE) AS requires_installation,
                COALESCE(sold.sold_count, 0) AS sold_device_count,
                prev.status AS previous_delivery_status
            FROM sasms.sales_orders so
            LEFT JOIN sasms.customers c ON c.id = so.customer_id
            LEFT JOIN LATERAL (
                SELECT BOOL_OR(COALESCE((to_jsonb(i) ->> 'requires_installation')::boolean, TRUE)) AS requires_installation
                FROM sasms.sales_order_items i
                WHERE i.order_id = so.id
            ) req ON TRUE
            LEFT JOIN LATERAL (
                SELECT COUNT(*) AS sold_count
                FROM sasms.order_devices od
                JOIN sasms.devices dev ON dev.id = od.device_id
                WHERE od.order_id = so.id
                  AND od.active = TRUE
                  AND dev.status = 'SOLD'
                  AND dev.sold_order_id = so.id
            ) sold ON TRUE
            LEFT JOIN LATERAL (
                SELECT d.status
                FROM sasms.deliveries d
                WHERE d.order_id = so.id
                ORDER BY d.scheduled_at DESC NULLS LAST, d.id DESC
                LIMIT 1
            ) prev ON TRUE
            WHERE so.status = 'PAID'
              AND sasms.has_permission(CAST(? AS uuid), 'logistics.manage', so.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR so.store_id = CAST(? AS uuid))
              AND NOT EXISTS (
                  SELECT 1
                  FROM sasms.deliveries d
                  WHERE d.order_id = so.id
                    AND d.status IN ('PLANNED', 'ASSIGNED', 'IN_TRANSIT', 'DELIVERED')
              )
              AND COALESCE(sold.sold_count, 0) > 0
            ORDER BY so.paid_at ASC, so.id ASC
            LIMIT ? OFFSET ?
            """;

    private static final String FIND_TECHNICIANS_SQL = """
            SELECT
                u.id,
                u.full_name,
                COALESCE(ur.store_id, CAST(? AS uuid)) AS store_id,
                u.is_active,
                COUNT(ta.id) FILTER (WHERE ta.status = 'ASSIGNED') AS active_assignments
            FROM sasms.users u
            JOIN sasms.user_roles ur ON ur.user_id = u.id AND ur.role_code = 'TECHNICIAN'
            LEFT JOIN sasms.technician_assignments ta ON ta.technician_id = u.id AND ta.status = 'ASSIGNED'
            WHERE u.is_active = TRUE
              AND EXISTS (
                  SELECT 1
                  FROM sasms.stores st
                  WHERE st.is_active = TRUE
                    AND (CAST(? AS uuid) IS NULL OR st.id = CAST(? AS uuid))
                    AND (ur.store_id IS NULL OR ur.store_id = st.id)
                    AND sasms.has_permission(CAST(? AS uuid), 'logistics.manage', st.id) = TRUE
                    AND sasms.has_permission(u.id, 'logistics.execute', st.id) = TRUE
              )
            GROUP BY u.id, u.full_name, ur.store_id, u.is_active
            ORDER BY u.full_name ASC, u.id ASC
            """;

    private static final String DELIVERY_SUMMARY_SELECT = """
            SELECT
                d.id AS delivery_id,
                d.order_id,
                o.code AS order_code,
                o.store_id,
                o.channel,
                c.full_name AS customer_name,
                c.phone AS customer_phone,
                d.address_snapshot,
                d.scheduled_at,
                (to_jsonb(d) ->> 'scheduled_end_at')::timestamptz AS scheduled_end_at,
                d.delivered_at,
                d.status AS delivery_status,
                ta.technician_id,
                tu.full_name AS technician_name,
                ta.status AS assignment_status,
                (to_jsonb(ta) ->> 'result_reference') AS result_reference,
                COALESCE(di.device_count, 0) AS device_count
            FROM sasms.deliveries d
            JOIN sasms.sales_orders o ON o.id = d.order_id
            JOIN sasms.technician_assignments ta ON ta.delivery_id = d.id
            LEFT JOIN sasms.users tu ON tu.id = ta.technician_id
            LEFT JOIN sasms.customers c ON c.id = o.customer_id
            LEFT JOIN LATERAL (
                SELECT COUNT(*) AS device_count
                FROM sasms.delivery_items item
                WHERE item.delivery_id = d.id
            ) di ON TRUE
            """;

    private static final String LIST_DELIVERIES_SQL = DELIVERY_SUMMARY_SELECT + """
            WHERE (sasms.has_permission(CAST(? AS uuid), 'logistics.manage', o.store_id) = TRUE
                   OR (ta.technician_id = CAST(? AS uuid)
                       AND sasms.has_permission(CAST(? AS uuid), 'logistics.execute', o.store_id) = TRUE))
              AND (CAST(? AS uuid) IS NULL OR o.store_id = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL OR d.status = CAST(? AS text))
              AND (CAST(? AS uuid) IS NULL OR ta.technician_id = CAST(? AS uuid))
            ORDER BY d.scheduled_at DESC NULLS LAST, d.id DESC
            LIMIT ? OFFSET ?
            """;

    private static final String FIND_DELIVERY_SUMMARY_SQL = DELIVERY_SUMMARY_SELECT + """
            WHERE d.id = CAST(? AS uuid)
            """;

    private static final String FIND_DELIVERY_DEVICES_SQL = """
            SELECT
                dev.id AS device_id,
                dev.product_id,
                p.sku,
                p.name AS product_name,
                dev.serial,
                dev.status AS device_status,
                COALESCE((to_jsonb(i) ->> 'requires_installation')::boolean, TRUE) AS requires_installation
            FROM sasms.delivery_items di
            JOIN sasms.devices dev ON dev.id = di.device_id
            JOIN sasms.products p ON p.id = dev.product_id
            JOIN sasms.order_devices od ON od.order_id = di.order_id AND od.device_id = di.device_id
            JOIN sasms.sales_order_items i ON i.id = od.order_item_id
            WHERE di.delivery_id = CAST(? AS uuid)
            ORDER BY p.sku ASC, dev.serial ASC, dev.id ASC
            """;

    private static final String FIND_DELIVERY_TIMELINE_SQL = """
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
                WHERE a.entity_type = 'delivery'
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
                WHERE o.aggregate_type = 'delivery'
                  AND o.aggregate_id = CAST(? AS uuid)
            ) events
            ORDER BY occurred_at DESC, id DESC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcLogisticsDispatchDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean hasAnyStorePermission(UUID actorId, String permissionCode) {
        Boolean allowed = jdbcTemplate.queryForObject(
                HAS_ANY_STORE_PERMISSION_SQL, Boolean.class, actorId, permissionCode);
        return Boolean.TRUE.equals(allowed);
    }

    @Override
    public Optional<DeliveryAccessContext> findDeliveryAccessContext(UUID deliveryId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_DELIVERY_ACCESS_CONTEXT_SQL,
                    (rs, rowNum) -> new DeliveryAccessContext(
                            rs.getObject("store_id", UUID.class),
                            rs.getObject("technician_id", UUID.class)),
                    deliveryId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<PendingDeliveryOrderResponse> findPendingOrders(UUID actorId, UUID storeId, int limit, int offset) {
        return jdbcTemplate.query(
                FIND_PENDING_ORDERS_SQL,
                (rs, rowNum) -> new PendingDeliveryOrderResponse(
                        rs.getObject("order_id", UUID.class),
                        rs.getString("order_code"),
                        rs.getObject("store_id", UUID.class),
                        rs.getString("channel"),
                        rs.getBigDecimal("total_amount"),
                        instant(rs.getTimestamp("paid_at")),
                        rs.getObject("customer_id", UUID.class),
                        rs.getString("customer_name"),
                        SensitiveValueMasker.maskPhone(rs.getString("customer_phone")),
                        rs.getString("customer_address"),
                        rs.getBoolean("requires_installation"),
                        rs.getInt("sold_device_count"),
                        rs.getString("previous_delivery_status")),
                actorId, storeId, storeId, limit, offset);
    }

    @Override
    public List<TechnicianOptionResponse> findTechnicians(UUID actorId, UUID storeId) {
        return jdbcTemplate.query(
                FIND_TECHNICIANS_SQL,
                (rs, rowNum) -> new TechnicianOptionResponse(
                        rs.getObject("id", UUID.class),
                        rs.getString("full_name"),
                        rs.getObject("store_id", UUID.class),
                        rs.getBoolean("is_active"),
                        rs.getInt("active_assignments")),
                storeId, storeId, storeId, actorId);
    }

    @Override
    public List<DeliverySummaryResponse> listDeliveries(
            UUID actorId,
            UUID storeId,
            String status,
            UUID technicianId,
            int limit,
            int offset) {
        return jdbcTemplate.query(
                LIST_DELIVERIES_SQL,
                (rs, rowNum) -> mapSummary(rs),
                actorId, actorId, actorId,
                storeId, storeId,
                status, status,
                technicianId, technicianId,
                limit, offset);
    }

    @Override
    public Optional<DeliverySummaryResponse> findDeliverySummary(UUID deliveryId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_DELIVERY_SUMMARY_SQL,
                    (rs, rowNum) -> mapSummary(rs),
                    deliveryId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<DeliveryDeviceItem> findDeliveryDevices(UUID deliveryId) {
        return jdbcTemplate.query(
                FIND_DELIVERY_DEVICES_SQL,
                (rs, rowNum) -> new DeliveryDeviceItem(
                        rs.getObject("device_id", UUID.class),
                        rs.getObject("product_id", UUID.class),
                        rs.getString("sku"),
                        rs.getString("product_name"),
                        SensitiveValueMasker.maskSerial(rs.getString("serial")),
                        rs.getString("device_status"),
                        rs.getBoolean("requires_installation")),
                deliveryId);
    }

    @Override
    public List<DeliveryAuditEvent> findDeliveryTimeline(UUID deliveryId) {
        return jdbcTemplate.query(
                FIND_DELIVERY_TIMELINE_SQL,
                (rs, rowNum) -> new DeliveryAuditEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("source"),
                        rs.getString("event_type"),
                        rs.getString("status"),
                        instant(rs.getTimestamp("occurred_at")),
                        rs.getString("actor_name")),
                deliveryId, deliveryId);
    }

    private static DeliverySummaryResponse mapSummary(ResultSet rs) throws SQLException {
        return new DeliverySummaryResponse(
                rs.getObject("delivery_id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getString("order_code"),
                rs.getObject("store_id", UUID.class),
                rs.getString("channel"),
                rs.getString("customer_name"),
                SensitiveValueMasker.maskPhone(rs.getString("customer_phone")),
                rs.getString("address_snapshot"),
                instant(rs.getTimestamp("scheduled_at")),
                instant(rs.getTimestamp("scheduled_end_at")),
                instant(rs.getTimestamp("delivered_at")),
                rs.getString("delivery_status"),
                rs.getObject("technician_id", UUID.class),
                rs.getString("technician_name"),
                rs.getString("assignment_status"),
                rs.getString("result_reference"),
                rs.getInt("device_count"));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
