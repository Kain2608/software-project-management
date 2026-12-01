package com.smartelectronicsupermarket.qr.data;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcQrDeviceLookupDataAccess implements QrDeviceLookupDataAccess {

    static final String FIND_BY_QR_TOKEN_SQL = """
            SELECT
                d.id,
                d.product_id,
                d.warehouse_id,
                d.status,
                wa.status AS warranty_status,
                wa.starts_on AS warranty_starts_on,
                wa.ends_on AS warranty_ends_on,
                wp.name AS policy_name,
                p.name AS product_name,
                p.sku,
                p.warranty_months,
                (to_jsonb(p) ->> 'requires_installation')::boolean AS requires_installation,
                d.sold_at
            FROM sasms.devices d
            JOIN sasms.warehouses w
                ON w.id = d.warehouse_id
            JOIN sasms.products p
                ON p.id = d.product_id
            LEFT JOIN LATERAL (
                SELECT wr.status, wr.starts_on, wr.ends_on, wr.policy_id
                FROM sasms.warranties wr
                WHERE wr.device_id = d.id
                ORDER BY (wr.status = 'ACTIVE') DESC, wr.starts_on DESC, wr.id DESC
                LIMIT 1
            ) wa ON TRUE
            LEFT JOIN sasms.warranty_policies wp
                ON wp.id = wa.policy_id
            WHERE d.qr_token = CAST(? AS uuid)
              AND sasms.has_permission(
                  CAST(? AS uuid),
                  'inventory.read',
                  w.store_id
              ) = TRUE
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcQrDeviceLookupDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<QrDeviceRecord> findByQrToken(UUID qrToken, UUID actorId) {
        requireValue(qrToken, "qrToken");
        requireValue(actorId, "actorId");

        return jdbcTemplate.query(
                FIND_BY_QR_TOKEN_SQL,
                statement -> {
                    statement.setObject(1, qrToken);
                    statement.setObject(2, actorId);
                },
                resultSet -> {
                    if (!resultSet.next()) {
                        return Optional.empty();
                    }

                    QrDeviceRecord record = new QrDeviceRecord(
                            resultSet.getObject(1, UUID.class),
                            resultSet.getObject(2, UUID.class),
                            resultSet.getObject(3, UUID.class),
                            resultSet.getString(4),
                            resultSet.getString(5),
                            resultSet.getObject(6, LocalDate.class),
                            resultSet.getObject(7, LocalDate.class),
                            resultSet.getString(8),
                            resultSet.getString(9),
                            resultSet.getString(10),
                            resultSet.getObject(11, Integer.class),
                            resultSet.getObject(12, Boolean.class),
                            toInstant(resultSet.getTimestamp(13)));

                    if (resultSet.next()) {
                        throw new IncorrectResultSizeDataAccessException(1, 2);
                    }
                    return Optional.of(record);
                });
    }

    private static Instant toInstant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static void requireValue(Object value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
    }
}
