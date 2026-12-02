package com.smartelectronicsupermarket.ai.data;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcAiEventRecorder implements AiEventRecorder {

    static final String INSERT_SQL = """
            INSERT INTO sasms.ai_recommendation_events
                (event_type, store_id, warehouse_id, product_id, source, actor_id)
            VALUES (?, CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), ?, CAST(? AS uuid))
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcAiEventRecorder(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void record(List<Row> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_SQL, rows, rows.size(), (ps, row) -> {
            ps.setString(1, row.eventType());
            ps.setString(2, row.storeId().toString());
            ps.setString(3, row.warehouseId().toString());
            ps.setString(4, row.productId().toString());
            ps.setString(5, row.source());
            ps.setString(6, row.actorId().toString());
        });
    }
}
