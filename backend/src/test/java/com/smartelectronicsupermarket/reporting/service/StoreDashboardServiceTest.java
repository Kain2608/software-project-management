package com.smartelectronicsupermarket.reporting.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.smartelectronicsupermarket.reporting.data.*;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class StoreDashboardServiceTest {
    private final StoreDashboardDataAccess data=mock(StoreDashboardDataAccess.class);
    private final PermissionChecker permissions=mock(PermissionChecker.class);
    private final StoreDashboardService service=new StoreDashboardService(data,permissions);
    private final UUID store=UUID.randomUUID(),actor=UUID.randomUUID();
    private final Instant from=Instant.parse("2026-11-01T00:00:00Z"),to=Instant.parse("2026-12-01T00:00:00Z");
    @Test void authorizedStoreReturnsRealMetricsAndAiIsNotAvailable(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.interactions(actor,store,from,to)).thenReturn(null);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(new BigDecimal("1200.00"),2,5,3,2,1));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiAcceptance(store,from,to)).thenReturn(AiAcceptanceRecord.EMPTY);
        var result=service.load(store,from,to,actor); assertEquals(new BigDecimal("1200.00"),result.grossPaidRevenue());
        assertNull(result.aiAcceptanceRate()); assertEquals("N/A_NO_ACCEPTANCE_EVENTS",result.aiAcceptanceState());
        assertEquals("UNAVAILABLE",result.refunds().state());
        assertNull(result.refunds().netRevenue());
        assertEquals("UNAVAILABLE",result.interactions().state());
    }
    @Test void deniedStoreNeverQueriesAggregates(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(false);
        assertThrows(AccessDeniedException.class,()->service.load(store,from,to,actor)); verifyNoInteractions(data);
    }
    @Test void invalidRangeFailsBeforePermissionOrDatabase(){
        assertThrows(IllegalArgumentException.class,()->service.load(store,to,from,actor));
        verifyNoInteractions(permissions,data);
    }
    @Test void aiEffectivenessIsStoreScopedAndShareIsComputedOnGrossRevenue(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(new BigDecimal("2000.00"),4,5,3,2,1));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiEffectiveness(store,from,to)).thenReturn(new AiEffectivenessRecord(2,3,new BigDecimal("250.00"),0,1,1,1));
        var ai=service.load(store,from,to,actor).aiEffectiveness();
        assertEquals("ATTRIBUTION_ESTIMATE",ai.state()); assertEquals(2,ai.attributedOrderCount());
        assertEquals(new BigDecimal("12.50"),ai.revenueSharePercent());
        assertEquals(Map.of("LLM",0L,"CACHE",1L,"RULE",1L,"MOCK",1L),ai.sourceBreakdown());
        verify(data).aiEffectiveness(store,from,to);
    }
    @Test void zeroGrossRevenueShowsNotAvailableInsteadOfDividingByZero(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(BigDecimal.ZERO,0,0,0,0,0));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiEffectiveness(store,from,to)).thenReturn(AiEffectivenessRecord.EMPTY);
        var ai=service.load(store,from,to,actor).aiEffectiveness();
        assertEquals("NO_ATTRIBUTED_SALES",ai.state()); assertNull(ai.revenueSharePercent());
        assertEquals(BigDecimal.ZERO,ai.attributedRevenue());
    }
    @Test void deniedStoreNeverReachesAiQuery(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(false);
        assertThrows(AccessDeniedException.class,()->service.load(store,from,to,actor));
        verify(data,never()).aiEffectiveness(any(),any(),any());
        verify(data,never()).aiAcceptance(any(),any(),any());
    }
    @Test void acceptanceRateComesFromStoredShownAndAcceptedEvents(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(BigDecimal.ZERO,0,0,0,0,0));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiAcceptance(store,from,to)).thenReturn(new AiAcceptanceRecord(8,3));
        var result=service.load(store,from,to,actor);
        assertEquals(new BigDecimal("37.50"),result.aiAcceptanceRate());
        assertEquals("MEASURED",result.aiAcceptanceState());
        verify(data).aiAcceptance(store,from,to);
    }
    @Test void noShownEventsIsNotAvailableInsteadOfDividingByZero(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(BigDecimal.ZERO,0,0,0,0,0));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiAcceptance(store,from,to)).thenReturn(new AiAcceptanceRecord(0,0));
        var result=service.load(store,from,to,actor);
        assertNull(result.aiAcceptanceRate()); assertEquals("N/A_NO_ACCEPTANCE_EVENTS",result.aiAcceptanceState());
    }
    @Test void databaseWithoutV009StillLoadsTheDashboardWithAcceptanceNotAvailable(){
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(BigDecimal.ZERO,0,0,0,0,0));
        when(data.topProducts(store,from,to,5)).thenReturn(List.of());
        when(data.aiAcceptance(store,from,to)).thenReturn(null);
        var result=service.load(store,from,to,actor);
        assertNull(result.aiAcceptanceRate()); assertEquals("N/A_EVENT_STORE_UNAVAILABLE",result.aiAcceptanceState());
    }
    @Test void separatesConfirmedRefundTotalsAndRecommendationAcceptance() {
        when(permissions.hasPermission(actor,"reports.read",store)).thenReturn(true);
        when(data.summary(store,from,to)).thenReturn(new StoreSummaryRecord(new BigDecimal("1000000"),1,0,0,0,0));
        when(data.refunds(actor,store,from,to)).thenReturn(new RefundMetrics(new BigDecimal("200000"),2,0));
        when(data.interactions(actor,store,from,to)).thenReturn(List.of(
                new InteractionMetrics("RULE_FALLBACK",18,4),new InteractionMetrics("MOCK",2,1)));
        var result=service.load(store,from,to,actor);
        assertEquals(new BigDecimal("800000"),result.refunds().netRevenue());
        assertEquals(new BigDecimal("25.00"),result.aiAcceptanceRate());
        assertEquals(5L,result.interactions().accepted());
        assertEquals(1L,result.interactions().sourceBreakdown().get("MOCK").accepted());
    }
}
