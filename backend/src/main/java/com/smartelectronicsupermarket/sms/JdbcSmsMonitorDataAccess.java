package com.smartelectronicsupermarket.sms;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsOutboxItemResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSmsMonitorDataAccess implements SmsMonitorDataAccess {

    private static final String HAS_ANY_SMS_VIEW_SQL = """
            SELECT EXISTS(
                SELECT 1
                FROM sasms.stores s
                WHERE s.is_active = TRUE
                  AND (sasms.has_permission(CAST(? AS uuid), 'warranty.manage', s.id) = TRUE
                       OR sasms.has_permission(CAST(? AS uuid), 'logistics.manage', s.id) = TRUE)
            )
            """;

    private static final String FIND_SMS_EVENT_CONTEXT_SQL = """
            SELECT
                ev.id AS event_id,
                ev.event_type,
                CASE ev.event_type
                    WHEN 'WarrantyActivated' THEN ow.store_id
                    WHEN 'DeliveryScheduled' THEN od.store_id
                END AS store_id,
                CASE ev.event_type
                    WHEN 'WarrantyActivated' THEN 'warranty.manage'
                    WHEN 'DeliveryScheduled' THEN 'logistics.manage'
                END AS required_permission
            FROM sasms.outbox_events ev
            LEFT JOIN sasms.warranties w ON w.id = ev.aggregate_id AND ev.event_type = 'WarrantyActivated'
            LEFT JOIN sasms.devices dev ON dev.id = w.device_id
            LEFT JOIN sasms.sales_orders ow ON ow.id = dev.sold_order_id
            LEFT JOIN sasms.deliveries del ON del.id = ev.aggregate_id AND ev.event_type = 'DeliveryScheduled'
            LEFT JOIN sasms.sales_orders od ON od.id = del.order_id
            WHERE ev.id = CAST(? AS uuid)
              AND ev.event_type IN ('WarrantyActivated', 'DeliveryScheduled')
            """;

    private static final String SMS_SELECT = """
            SELECT
                ev.id,
                ev.aggregate_type,
                ev.aggregate_id,
                ev.event_type,
                COALESCE(to_jsonb(ev) ->> 'notification_status', 'QUEUED') AS notification_status,
                ev.attempts,
                COALESCE(cw.phone, cd.phone) AS customer_phone,
                to_jsonb(ev) ->> 'provider_reference' AS provider_reference,
                to_jsonb(ev) ->> 'notification_error_code' AS error_code,
                COALESCE(ow.store_id, od.store_id) AS store_id,
                COALESCE(ow.id, od.id) AS order_id,
                COALESCE(ow.code, od.code) AS order_code,
                ev.created_at,
                ev.published_at,
                CASE
                    WHEN COALESCE(to_jsonb(ev) ->> 'notification_status', 'QUEUED') = 'FAILED' AND ev.attempts < 3 THEN
                        CASE ev.event_type
                            WHEN 'WarrantyActivated' THEN sasms.has_permission(CAST(? AS uuid), 'warranty.manage', ow.store_id)
                            WHEN 'DeliveryScheduled' THEN sasms.has_permission(CAST(? AS uuid), 'logistics.manage', od.store_id)
                            ELSE FALSE
                        END
                    ELSE FALSE
                END AS can_requeue
            FROM sasms.outbox_events ev
            LEFT JOIN sasms.warranties w ON w.id = ev.aggregate_id AND ev.event_type = 'WarrantyActivated'
            LEFT JOIN sasms.devices dev ON dev.id = w.device_id
            LEFT JOIN sasms.sales_orders ow ON ow.id = dev.sold_order_id
            LEFT JOIN sasms.customers cw ON cw.id = COALESCE(w.customer_id, ow.customer_id)
            LEFT JOIN sasms.deliveries del ON del.id = ev.aggregate_id AND ev.event_type = 'DeliveryScheduled'
            LEFT JOIN sasms.sales_orders od ON od.id = del.order_id
            LEFT JOIN sasms.customers cd ON cd.id = od.customer_id
            WHERE ev.event_type IN ('WarrantyActivated', 'DeliveryScheduled')
              AND (
                  (ev.event_type = 'WarrantyActivated'
                   AND sasms.has_permission(CAST(? AS uuid), 'warranty.manage', ow.store_id) = TRUE)
                  OR
                  (ev.event_type = 'DeliveryScheduled'
                   AND (sasms.has_permission(CAST(? AS uuid), 'logistics.manage', od.store_id) = TRUE
                        OR sasms.has_permission(CAST(? AS uuid), 'warranty.manage', od.store_id) = TRUE))
              )
            """;

    private static final String LIST_SMS_EVENTS_SQL = SMS_SELECT + """
              AND (CAST(? AS uuid) IS NULL OR COALESCE(ow.store_id, od.store_id) = CAST(? AS uuid))
              AND (CAST(? AS text) IS NULL OR COALESCE(to_jsonb(ev) ->> 'notification_status', 'QUEUED') = CAST(? AS text))
            ORDER BY ev.created_at DESC, ev.id DESC
            LIMIT ?
            """;

    private static final String FIND_SMS_EVENT_BY_ID_SQL = SMS_SELECT + """
              AND ev.id = CAST(? AS uuid)
            """;

    private static final String REQUEUE_SMS_SQL = """
            SELECT sasms.requeue_failed_sms(CAST(? AS uuid), CAST(? AS uuid))
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcSmsMonitorDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean hasAnySmsViewPermission(UUID actorId) {
        Boolean allowed = jdbcTemplate.queryForObject(HAS_ANY_SMS_VIEW_SQL, Boolean.class, actorId, actorId);
        return Boolean.TRUE.equals(allowed);
    }

    @Override
    public Optional<SmsEventContext> findSmsEventContext(UUID eventId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_SMS_EVENT_CONTEXT_SQL,
                    (rs, rowNum) -> new SmsEventContext(
                            rs.getObject("event_id", UUID.class),
                            rs.getString("event_type"),
                            rs.getObject("store_id", UUID.class),
                            rs.getString("required_permission")),
                    eventId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public List<SmsOutboxItemResponse> listSmsEvents(UUID actorId, UUID storeId, String status, int limit) {
        return jdbcTemplate.query(
                LIST_SMS_EVENTS_SQL,
                (rs, rowNum) -> mapItem(rs),
                actorId, actorId, actorId, actorId, actorId,
                storeId, storeId,
                status, status,
                limit);
    }

    @Override
    public Optional<SmsOutboxItemResponse> findSmsEventById(UUID actorId, UUID eventId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    FIND_SMS_EVENT_BY_ID_SQL,
                    (rs, rowNum) -> mapItem(rs),
                    actorId, actorId, actorId, actorId, actorId,
                    eventId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void requeueFailedSms(UUID eventId, UUID actorId) {
        jdbcTemplate.execute((java.sql.Connection con) -> {
            try (var ps = con.prepareStatement(REQUEUE_SMS_SQL)) {
                ps.setObject(1, eventId);
                ps.setObject(2, actorId);
                ps.execute();
            }
            return null;
        });
    }

    private static SmsOutboxItemResponse mapItem(ResultSet rs) throws SQLException {
        return new SmsOutboxItemResponse(
                rs.getObject("id", UUID.class),
                rs.getString("aggregate_type"),
                rs.getObject("aggregate_id", UUID.class),
                rs.getString("event_type"),
                rs.getString("notification_status"),
                rs.getInt("attempts"),
                3,
                SensitiveValueMasker.maskPhone(rs.getString("customer_phone")),
                rs.getString("provider_reference"),
                rs.getString("error_code"),
                rs.getObject("store_id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getString("order_code"),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("published_at")),
                rs.getBoolean("can_requeue"));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
