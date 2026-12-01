package com.smartelectronicsupermarket.warranty.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyClaimSummary;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyEligibilityResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyPolicySummary;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyRecordResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWarrantyDataAccess implements WarrantyDataAccess {

    private static final String HAS_ANY_WARRANTY_MANAGE_SQL = """
            SELECT EXISTS(
                SELECT 1
                FROM sasms.stores s
                WHERE s.is_active = TRUE
                  AND sasms.has_permission(CAST(? AS uuid), 'warranty.manage', s.id) = TRUE
            )
            """;

    private static final String FIND_DEVICE_SCOPE_SQL = """
            SELECT d.id AS device_id, d.sold_order_id, o.store_id
            FROM sasms.devices d
            LEFT JOIN sasms.sales_orders o ON o.id = d.sold_order_id
            WHERE d.id = CAST(? AS uuid)
            """;

    private static final String FIND_EXISTING_WARRANTY_ID_SQL = """
            SELECT id
            FROM sasms.warranties
            WHERE device_id = CAST(? AS uuid)
            ORDER BY (status = 'ACTIVE') DESC, starts_on DESC, id ASC
            LIMIT 1
            """;

    private static final String ACTIVATE_WARRANTY_SQL = """
            SELECT CASE WHEN EXISTS (SELECT 1 FROM sasms.warranties w WHERE w.device_id = d.id)
                  OR p.warranty_months = (SELECT duration_months FROM sasms.warranty_policies WHERE code = 'WAR-12')
                THEN sasms.activate_warranty(d.id, CAST(? AS uuid)) END
            FROM sasms.devices d JOIN sasms.products p ON p.id = d.product_id
            WHERE d.id = CAST(? AS uuid)
            """;

    private static final String WARRANTY_SELECT = """
            SELECT
                w.id AS warranty_id,
                w.device_id,
                d.serial,
                p.sku,
                p.name AS product_name,
                p.warranty_months AS product_catalog_warranty_months,
                wp.code AS policy_code,
                wp.duration_months AS policy_duration_months,
                w.customer_id,
                c.full_name AS customer_name,
                c.phone AS customer_phone,
                w.starts_on,
                w.ends_on,
                w.status,
                (to_jsonb(w) ->> 'activation_basis') AS activation_basis,
                (to_jsonb(w) ->> 'activated_at')::timestamptz AS activated_at,
                o.id AS order_id,
                o.code AS order_code,
                o.store_id,
                (to_jsonb(sms) ->> 'notification_status') AS sms_status
            FROM sasms.warranties w
            JOIN sasms.warranty_policies wp ON wp.id = w.policy_id
            JOIN sasms.devices d ON d.id = w.device_id
            JOIN sasms.products p ON p.id = d.product_id
            JOIN sasms.customers c ON c.id = w.customer_id
            JOIN sasms.sales_orders o ON o.id = d.sold_order_id
            LEFT JOIN sasms.outbox_events sms
                ON sms.aggregate_id = w.id
               AND sms.event_type = 'WarrantyActivated'
            """;

    private static final String FIND_WARRANTY_BY_ID_SQL = WARRANTY_SELECT + """
            WHERE w.id = CAST(? AS uuid)
            """;

    private static final String LIST_WARRANTIES_SQL = WARRANTY_SELECT + """
            WHERE sasms.has_permission(CAST(? AS uuid), 'warranty.manage', o.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR o.store_id = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL
                   OR o.code ILIKE ('%' || CAST(? AS text) || '%')
                   OR p.sku ILIKE ('%' || CAST(? AS text) || '%')
                   OR p.name ILIKE ('%' || CAST(? AS text) || '%')
                   OR c.full_name ILIKE ('%' || CAST(? AS text) || '%'))
            ORDER BY w.starts_on DESC, w.id DESC
            LIMIT ?
            """;

    private static final String LIST_SOLD_DEVICES_SQL = """
            SELECT
                d.id AS device_id,
                d.serial,
                d.product_id,
                p.sku,
                p.name AS product_name,
                p.warranty_months AS product_catalog_warranty_months,
                o.store_id,
                o.id AS sold_order_id,
                o.code AS order_code,
                d.sold_at,
                o.status AS order_status,
                o.channel AS order_channel,
                o.customer_id,
                c.full_name AS customer_name,
                COALESCE((to_jsonb(i) ->> 'requires_installation')::boolean, TRUE) AS requires_installation,
                ld.delivery_status,
                ld.assignment_status,
                inst.completed_at AS installation_completed_at,
                COALESCE(p.warranty_months = (
                    SELECT duration_months FROM sasms.warranty_policies WHERE code = 'WAR-12'
                ), FALSE) AS matches_default_policy,
                ew.id AS existing_warranty_id,
                ew.status AS existing_warranty_status
            FROM sasms.devices d
            JOIN sasms.products p ON p.id = d.product_id
            JOIN sasms.sales_orders o ON o.id = d.sold_order_id
            JOIN sasms.order_devices od ON od.device_id = d.id AND od.order_id = o.id AND od.active = TRUE
            JOIN sasms.sales_order_items i ON i.id = od.order_item_id
            LEFT JOIN sasms.customers c ON c.id = o.customer_id
            LEFT JOIN LATERAL (
                SELECT del.status AS delivery_status, ta.status AS assignment_status
                FROM sasms.delivery_items di
                JOIN sasms.deliveries del ON del.id = di.delivery_id
                LEFT JOIN sasms.technician_assignments ta ON ta.delivery_id = del.id
                WHERE di.device_id = d.id AND di.order_id = o.id
                ORDER BY del.scheduled_at DESC NULLS LAST, del.id DESC
                LIMIT 1
            ) ld ON TRUE
            LEFT JOIN LATERAL (
                SELECT MIN(ta.completed_at) AS completed_at
                FROM sasms.delivery_items di
                JOIN sasms.deliveries del ON del.id = di.delivery_id
                JOIN sasms.technician_assignments ta ON ta.delivery_id = del.id
                WHERE di.device_id = d.id
                  AND di.order_id = o.id
                  AND del.status = 'DELIVERED'
                  AND ta.status = 'COMPLETED'
            ) inst ON TRUE
            LEFT JOIN LATERAL (
                SELECT wr.id, wr.status
                FROM sasms.warranties wr
                WHERE wr.device_id = d.id
                ORDER BY (wr.status = 'ACTIVE') DESC, wr.starts_on DESC, wr.id ASC
                LIMIT 1
            ) ew ON TRUE
            WHERE d.status = 'SOLD'
              AND sasms.has_permission(CAST(? AS uuid), 'warranty.manage', o.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR o.store_id = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL
                   OR o.code ILIKE ('%' || CAST(? AS text) || '%')
                   OR p.sku ILIKE ('%' || CAST(? AS text) || '%')
                   OR p.name ILIKE ('%' || CAST(? AS text) || '%')
                   OR coalesce(c.full_name, '') ILIKE ('%' || CAST(? AS text) || '%'))
            ORDER BY d.sold_at DESC NULLS LAST, d.id DESC
            LIMIT ?
            """;

    private static final String LIST_CLAIMS_SQL = """
            SELECT
                wc.id,
                wc.code,
                wc.warranty_id,
                p.sku AS device_sku,
                d.serial,
                wc.status,
                wc.description,
                wc.opened_at,
                wc.resolved_at
            FROM sasms.warranty_claims wc
            JOIN sasms.warranties w ON w.id = wc.warranty_id
            JOIN sasms.devices d ON d.id = w.device_id
            JOIN sasms.products p ON p.id = d.product_id
            JOIN sasms.sales_orders o ON o.id = d.sold_order_id
            WHERE sasms.has_permission(CAST(? AS uuid), 'warranty.manage', o.store_id) = TRUE
              AND (CAST(? AS uuid) IS NULL OR o.store_id = CAST(? AS uuid))
            ORDER BY wc.opened_at DESC, wc.id DESC
            LIMIT ?
            """;

    private static final String LIST_POLICIES_SQL = """
            SELECT id, code, name, duration_months, terms
            FROM sasms.warranty_policies
            ORDER BY code ASC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcWarrantyDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean hasAnyStoreWarrantyManage(UUID actorId) {
        Boolean allowed = jdbcTemplate.queryForObject(HAS_ANY_WARRANTY_MANAGE_SQL, Boolean.class, actorId);
        return Boolean.TRUE.equals(allowed);
    }

    @Override
    public Optional<DeviceWarrantyScope> findDeviceScope(UUID deviceId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_DEVICE_SCOPE_SQL,
                    (rs, rowNum) -> new DeviceWarrantyScope(
                            rs.getObject("device_id", UUID.class),
                            rs.getObject("sold_order_id", UUID.class),
                            rs.getObject("store_id", UUID.class)),
                    deviceId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<UUID> findExistingWarrantyId(UUID deviceId) {
        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(FIND_EXISTING_WARRANTY_ID_SQL, UUID.class, deviceId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public UUID activateWarranty(UUID deviceId, UUID actorId) {
        return jdbcTemplate.queryForObject(ACTIVATE_WARRANTY_SQL, UUID.class, actorId, deviceId);
    }

    @Override
    public Optional<WarrantyRecordResponse> findWarrantyById(UUID warrantyId) {
        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(FIND_WARRANTY_BY_ID_SQL, (rs, rowNum) -> mapWarranty(rs), warrantyId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<WarrantyRecordResponse> listWarranties(UUID actorId, UUID storeId, String query, int limit) {
        return jdbcTemplate.query(
                LIST_WARRANTIES_SQL,
                (rs, rowNum) -> mapWarranty(rs),
                actorId, storeId, storeId,
                query, query, query, query, query,
                limit);
    }

    @Override
    public List<WarrantyEligibilityResponse> listSoldDevices(UUID actorId, UUID storeId, String query, int limit) {
        return jdbcTemplate.query(
                LIST_SOLD_DEVICES_SQL,
                (rs, rowNum) -> mapEligibility(rs),
                actorId, storeId, storeId,
                query, query, query, query, query,
                limit);
    }

    @Override
    public List<WarrantyClaimSummary> listClaims(UUID actorId, UUID storeId, int limit) {
        return jdbcTemplate.query(
                LIST_CLAIMS_SQL,
                (rs, rowNum) -> new WarrantyClaimSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getObject("warranty_id", UUID.class),
                        rs.getString("device_sku"),
                        SensitiveValueMasker.maskSerial(rs.getString("serial")),
                        rs.getString("status"),
                        rs.getString("description"),
                        instant(rs.getTimestamp("opened_at")),
                        instant(rs.getTimestamp("resolved_at"))),
                actorId, storeId, storeId, limit);
    }

    @Override
    public List<WarrantyPolicySummary> listPolicies() {
        return jdbcTemplate.query(
                LIST_POLICIES_SQL,
                (rs, rowNum) -> new WarrantyPolicySummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getInt("duration_months"),
                        rs.getString("terms")));
    }

    private static WarrantyRecordResponse mapWarranty(ResultSet rs) throws SQLException {
        int catalogMonths = rs.getInt("product_catalog_warranty_months");
        int policyMonths = rs.getInt("policy_duration_months");
        return new WarrantyRecordResponse(
                rs.getObject("warranty_id", UUID.class),
                rs.getObject("device_id", UUID.class),
                SensitiveValueMasker.maskSerial(rs.getString("serial")),
                rs.getString("sku"),
                rs.getString("product_name"),
                catalogMonths,
                rs.getString("policy_code"),
                policyMonths,
                rs.getObject("customer_id", UUID.class),
                rs.getString("customer_name"),
                SensitiveValueMasker.maskPhone(rs.getString("customer_phone")),
                rs.getObject("starts_on", LocalDate.class),
                rs.getObject("ends_on", LocalDate.class),
                rs.getString("status"),
                rs.getString("activation_basis"),
                instant(rs.getTimestamp("activated_at")),
                rs.getObject("order_id", UUID.class),
                rs.getString("order_code"),
                rs.getObject("store_id", UUID.class),
                rs.getString("sms_status"),
                buildMismatchNote(catalogMonths, policyMonths));
    }

    private static WarrantyEligibilityResponse mapEligibility(ResultSet rs) throws SQLException {
        int catalogMonths = rs.getInt("product_catalog_warranty_months");
        String orderStatus = rs.getString("order_status");
        UUID customerId = rs.getObject("customer_id", UUID.class);
        boolean requiresInstall = rs.getBoolean("requires_installation");
        Instant completedAt = instant(rs.getTimestamp("installation_completed_at"));
        UUID existingWarrantyId = rs.getObject("existing_warranty_id", UUID.class);

        List<String> blockers = new ArrayList<>();
        if (existingWarrantyId == null) {
            if (!"PAID".equals(orderStatus)) {
                blockers.add("ORDER_NOT_PAID");
            }
            if (customerId == null) {
                blockers.add("MISSING_CUSTOMER_IDENTITY");
            }
            if (requiresInstall && completedAt == null) {
                blockers.add("INSTALLATION_NOT_COMPLETED");
            }
            if (!rs.getBoolean("matches_default_policy")) {
                blockers.add("WARRANTY_POLICY_MISMATCH");
            }
        }
        boolean eligible = existingWarrantyId == null && blockers.isEmpty();

        return new WarrantyEligibilityResponse(
                rs.getObject("device_id", UUID.class),
                SensitiveValueMasker.maskSerial(rs.getString("serial")),
                rs.getObject("product_id", UUID.class),
                rs.getString("sku"),
                rs.getString("product_name"),
                catalogMonths,
                rs.getObject("store_id", UUID.class),
                rs.getObject("sold_order_id", UUID.class),
                rs.getString("order_code"),
                instant(rs.getTimestamp("sold_at")),
                orderStatus,
                rs.getString("order_channel"),
                customerId,
                rs.getString("customer_name"),
                requiresInstall,
                rs.getString("delivery_status"),
                rs.getString("assignment_status"),
                completedAt,
                existingWarrantyId,
                rs.getString("existing_warranty_status"),
                eligible,
                List.copyOf(blockers),
                buildMismatchNote(catalogMonths, 12));
    }

    private static String buildMismatchNote(int catalogMonths, int activePolicyMonths) {
        if (catalogMonths == activePolicyMonths) {
            return null;
        }
        return "Danh mục sản phẩm cấu hình " + catalogMonths
                + " tháng; chính sách kích hoạt chuẩn đang áp dụng " + activePolicyMonths
                + " tháng (đề xuất điều chỉnh thời hạn theo sản phẩm đang chờ phê duyệt).";
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
