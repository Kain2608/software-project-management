package com.smartelectronicsupermarket.reporting.data;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcStoreDashboardDataAccessTest {
    @Test void summaryUsesOnlyPaidOrdersAndServerSideStoreFilters(){
        assertTrue(JdbcStoreDashboardDataAccess.SUMMARY_SQL.contains("o.status='PAID'"));
        assertTrue(JdbcStoreDashboardDataAccess.SUMMARY_SQL.contains("o.store_id=CAST(? AS uuid)"));
        assertTrue(JdbcStoreDashboardDataAccess.SUMMARY_SQL.contains("w.store_id=CAST(? AS uuid)"));
        assertTrue(JdbcStoreDashboardDataAccess.SUMMARY_SQL.contains("d.status='IN_STOCK'"));
        assertFalse(JdbcStoreDashboardDataAccess.SUMMARY_SQL.toLowerCase().contains("customer"));
    }
    @Test void productAggregationIsPaidScopedAndBounded(){
        assertTrue(JdbcStoreDashboardDataAccess.PRODUCTS_SQL.contains("o.status='PAID'"));
        assertTrue(JdbcStoreDashboardDataAccess.PRODUCTS_SQL.contains("LIMIT ?"));
    }
    @Test void aiAttributionIsPaidStoreScopedFromTheOrderAndCountsEachLineOnce(){
        String sql=JdbcStoreDashboardDataAccess.AI_SQL;
        assertTrue(sql.contains("o.status='PAID'"));
        assertTrue(sql.contains("o.store_id=CAST(? AS uuid)"));
        assertTrue(sql.contains("o.paid_at>=? AND o.paid_at<?"));
        assertTrue(sql.contains("LATERAL")&&sql.contains("LIMIT 1"));
        assertTrue(sql.contains("r.created_at>=o.created_at AND r.created_at<=o.paid_at"));
        assertTrue(sql.contains("s.id<>i.id"));
        assertFalse(sql.toLowerCase().contains("customer"));
        assertEquals(3,sql.chars().filter(c->c=='?').count());
    }
    @Test void acceptanceCountsOnlyThisStoresEventsInTheHalfOpenRange(){
        String sql=JdbcStoreDashboardDataAccess.ACCEPTANCE_SQL;
        assertTrue(sql.contains("sasms.ai_recommendation_events"));
        assertTrue(sql.contains("e.store_id=CAST(? AS uuid)"));
        assertTrue(sql.contains("e.created_at>=? AND e.created_at<?"));
        assertTrue(sql.contains("event_type='SHOWN'")&&sql.contains("event_type='ACCEPTED'"));
        assertEquals(3,sql.chars().filter(c->c=='?').count());
    }
    @Test void missingEventTableReturnsNullWithoutQueryingIt(){
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(JdbcStoreDashboardDataAccess.EVENT_STORE_SQL,Boolean.class)).thenReturn(false);
        var access=new JdbcStoreDashboardDataAccess(jdbc);
        assertNull(access.aiAcceptance(UUID.randomUUID(),Instant.EPOCH,Instant.now()));
        verify(jdbc,never()).queryForObject(eq(JdbcStoreDashboardDataAccess.ACCEPTANCE_SQL),any(RowMapper.class),any(Object[].class));
    }
    @SuppressWarnings("unchecked")
    @Test void presentEventTableIsCheckedOnceThenCounted(){
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(JdbcStoreDashboardDataAccess.EVENT_STORE_SQL,Boolean.class)).thenReturn(true);
        when(jdbc.queryForObject(eq(JdbcStoreDashboardDataAccess.ACCEPTANCE_SQL),any(RowMapper.class),any(Object[].class)))
                .thenReturn(new AiAcceptanceRecord(4,1));
        var access=new JdbcStoreDashboardDataAccess(jdbc);
        UUID store=UUID.randomUUID();
        assertEquals(new AiAcceptanceRecord(4,1),access.aiAcceptance(store,Instant.EPOCH,Instant.now()));
        assertEquals(new AiAcceptanceRecord(4,1),access.aiAcceptance(store,Instant.EPOCH,Instant.now()));
        verify(jdbc,times(1)).queryForObject(anyString(),eq(Boolean.class));
    }
}
