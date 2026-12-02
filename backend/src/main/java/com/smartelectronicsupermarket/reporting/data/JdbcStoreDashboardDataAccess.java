package com.smartelectronicsupermarket.reporting.data;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcStoreDashboardDataAccess implements StoreDashboardDataAccess {
    static final String SUMMARY_SQL="""
            SELECT paid.gross,paid.paid_orders,stock.available_devices,
                   movements.received,movements.sold,movements.returned
            FROM (
              SELECT COALESCE(sum(o.total_amount),0) gross,count(*) paid_orders
              FROM sasms.sales_orders o
              WHERE o.store_id=CAST(? AS uuid) AND o.status='PAID' AND o.paid_at>=? AND o.paid_at<?
            ) paid
            CROSS JOIN (
              SELECT count(*) available_devices
              FROM sasms.devices d JOIN sasms.warehouses w ON w.id=d.warehouse_id
              WHERE w.store_id=CAST(? AS uuid) AND d.status='IN_STOCK'
            ) stock
            CROSS JOIN (
              SELECT count(*) FILTER (WHERE m.kind='RECEIVE') received,
                     count(*) FILTER (WHERE m.kind='SALE') sold,
                     count(*) FILTER (WHERE m.kind='RETURN') returned
              FROM sasms.inventory_movements m JOIN sasms.warehouses w ON w.id=m.warehouse_id
              WHERE w.store_id=CAST(? AS uuid) AND m.created_at>=? AND m.created_at<?
            ) movements
            """;
    static final String PRODUCTS_SQL="""
            SELECT p.id,p.sku,p.name,sum(i.quantity)::bigint quantity,sum(i.line_total) amount
            FROM sasms.sales_orders o JOIN sasms.sales_order_items i ON i.order_id=o.id
            JOIN sasms.products p ON p.id=i.product_id
            WHERE o.store_id=CAST(? AS uuid) AND o.status='PAID' AND o.paid_at>=? AND o.paid_at<?
            GROUP BY p.id,p.sku,p.name ORDER BY quantity DESC,p.sku ASC LIMIT ?
            """;
    /**
     * One row per PAID order line whose product was recommended (for another line of the same order) while the
     * order was open. The LATERAL keeps only the earliest matching recommendation, so a line is counted once
     * and attributed to exactly one source. Store scope comes from the order, never from the client.
     */
    static final String AI_SQL="""
            SELECT count(DISTINCT o.id) orders,count(*) items,COALESCE(sum(i.line_total),0) revenue,
                   count(*) FILTER (WHERE rec.source='LLM') llm,
                   count(*) FILTER (WHERE rec.source='CACHE') cache,
                   count(*) FILTER (WHERE rec.source='RULE') rule,
                   count(*) FILTER (WHERE rec.source='MOCK') mock
            FROM sasms.sales_orders o
            JOIN sasms.sales_order_items i ON i.order_id=o.id
            CROSS JOIN LATERAL (
              SELECT CASE WHEN r.source IN ('LLM', 'CACHE')
                           AND r.model_version IN ('gpt-4o-mini-2024-07-18', 'gemini-2.5-flash')
                          THEN 'MOCK' ELSE r.source END AS source
              FROM sasms.ai_recommendations r
              WHERE r.recommended_product_id=i.product_id
                AND r.created_at>=o.created_at AND r.created_at<=o.paid_at
                AND EXISTS (SELECT 1 FROM sasms.sales_order_items s
                            WHERE s.order_id=o.id AND s.product_id=r.source_product_id AND s.id<>i.id)
              ORDER BY r.created_at ASC, r.id ASC LIMIT 1
            ) rec
            WHERE o.store_id=CAST(? AS uuid) AND o.status='PAID' AND o.paid_at>=? AND o.paid_at<?
            """;
    static final String ACCEPTANCE_SQL="""
            SELECT count(*) FILTER (WHERE e.event_type='SHOWN') shown,
                   count(*) FILTER (WHERE e.event_type='ACCEPTED') accepted
            FROM sasms.ai_recommendation_events e
            WHERE e.store_id=CAST(? AS uuid) AND e.created_at>=? AND e.created_at<?
            """;
    /** V009 may not be applied yet on an older database; to_regclass needs no privilege and never throws. */
    static final String EVENT_STORE_SQL="SELECT to_regclass('sasms.ai_recommendation_events') IS NOT NULL";
    private final JdbcTemplate jdbc;
    /** Once V009 is seen it stays applied, so the catalog lookup is skipped afterwards. */
    private volatile boolean eventStorePresent;
    public JdbcStoreDashboardDataAccess(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @Override
    public RefundMetrics refunds(UUID actor, UUID store, Instant from, Instant to) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT has_table_privilege(to_regclass('returns_api.refunds'),'SELECT')
                  AND has_schema_privilege(to_regnamespace('returns_api'),'USAGE')
                """, Boolean.class))) return null;
        Timestamp start=Timestamp.from(from), end=Timestamp.from(to);
        return jdbc.queryForObject("""
                SELECT coalesce(sum(r.amount),0) amount, count(*) refunds,
                  (SELECT count(*) FROM sasms.outbox_events e JOIN sasms.returns x ON x.id=e.aggregate_id
                    JOIN sasms.sales_orders o ON o.id=x.order_id
                    WHERE o.store_id=? AND e.aggregate_type='return' AND e.event_type='ReturnExchanged'
                      AND e.created_at>=? AND e.created_at<? AND sasms.has_permission(?,'reports.read',o.store_id)
                  ) exchanges
                FROM returns_api.refunds r JOIN sasms.sales_orders o ON o.id=r.order_id
                WHERE o.store_id=? AND r.status='CONFIRMED' AND r.resolved_at>=? AND r.resolved_at<?
                  AND sasms.has_permission(?,'reports.read',o.store_id)
                """, (rs,n)->new RefundMetrics(rs.getBigDecimal("amount"),rs.getLong("refunds"),rs.getLong("exchanges")),
                store,start,end,actor,store,start,end,actor);
    }

    @Override
    public List<InteractionMetrics> interactions(UUID actor, UUID store, Instant from, Instant to) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT has_function_privilege(to_regprocedure(
                  'sasms_bi.interaction_metrics(uuid,uuid,timestamp with time zone,timestamp with time zone)'), 'EXECUTE')
                  AND has_schema_privilege(to_regnamespace('sasms_bi'),'USAGE')
                """, Boolean.class))) return null;
        return jdbc.query("SELECT * FROM sasms_bi.interaction_metrics(?,?,?,?)",
                (rs,n)->new InteractionMetrics(rs.getString("source"),rs.getLong("shown"),rs.getLong("accepted")),
                actor,store,Timestamp.from(from),Timestamp.from(to));
    }
    @Override public StoreSummaryRecord summary(UUID storeId,Instant from,Instant to){
        Timestamp f=Timestamp.from(from),t=Timestamp.from(to);
        return jdbc.queryForObject(SUMMARY_SQL,(rs,n)->new StoreSummaryRecord(rs.getBigDecimal("gross"),
                rs.getLong("paid_orders"),rs.getLong("available_devices"),rs.getLong("received"),
                rs.getLong("sold"),rs.getLong("returned")),storeId,f,t,storeId,storeId,f,t);
    }
    @Override public AiEffectivenessRecord aiEffectiveness(UUID storeId,Instant from,Instant to){
        return jdbc.queryForObject(AI_SQL,(rs,n)->new AiEffectivenessRecord(rs.getLong("orders"),rs.getLong("items"),
                rs.getBigDecimal("revenue"),rs.getLong("llm"),rs.getLong("cache"),rs.getLong("rule"),rs.getLong("mock")),
                storeId,Timestamp.from(from),Timestamp.from(to));
    }
    /** Returns null when the event table does not exist yet, so the dashboard shows N/A instead of failing. */
    @Override public AiAcceptanceRecord aiAcceptance(UUID storeId,Instant from,Instant to){
        if(!eventStorePresent){
            if(!Boolean.TRUE.equals(jdbc.queryForObject(EVENT_STORE_SQL,Boolean.class))) return null;
            eventStorePresent=true;
        }
        return jdbc.queryForObject(ACCEPTANCE_SQL,(rs,n)->new AiAcceptanceRecord(rs.getLong("shown"),rs.getLong("accepted")),
                storeId,Timestamp.from(from),Timestamp.from(to));
    }
    @Override public List<ProductSalesRecord> topProducts(UUID storeId,Instant from,Instant to,int limit){
        return jdbc.query(PRODUCTS_SQL,(rs,n)->new ProductSalesRecord(rs.getObject("id",UUID.class),
                rs.getString("sku"),rs.getString("name"),rs.getLong("quantity"),rs.getBigDecimal("amount")),
                storeId,Timestamp.from(from),Timestamp.from(to),limit);
    }
}
