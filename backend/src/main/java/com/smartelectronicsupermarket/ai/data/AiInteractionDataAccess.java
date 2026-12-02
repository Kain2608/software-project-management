package com.smartelectronicsupermarket.ai.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AiInteractionDataAccess {
    private final JdbcTemplate jdbc;

    public AiInteractionDataAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(timeout = 1)
    public Map<UUID, UUID> issue(UUID actor, UUID store, UUID warehouse, List<UUID> products, String source) {
        String ids = products.stream().map(UUID::toString).collect(Collectors.joining(","));
        Map<UUID, UUID> issued = new LinkedHashMap<>();
        jdbc.query("""
                SELECT * FROM sasms_bi.issue(?,?,?,string_to_array(?,',')::uuid[],?)
                """, rs -> {
            issued.put(rs.getObject("product_id", UUID.class), rs.getObject("recommendation_id", UUID.class));
        }, actor, store, warehouse, ids, source);
        return Map.copyOf(issued);
    }

    /**
     * V010 sasms_bi.record_event: RECORDED, or DUPLICATE for a repeat. The function rejects unknown/foreign
     * recommendations (P0002 -> 404), ACCEPTED without SHOWN or an expired id (SF409 -> 409), bad input (SF400)
     * and missing ai.use (42501 -> 403); ApiExceptionHandler maps those SQLSTATEs.
     */
    public String record(UUID actor, UUID store, UUID warehouse, UUID recommendation, String kind) {
        return jdbc.queryForObject("SELECT sasms_bi.record_event(?,?,?,?,?)", String.class,
                actor, store, warehouse, recommendation, kind);
    }
}
