package com.smartelectronicsupermarket.ai.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.GeminiLiveAdapter;
import com.smartelectronicsupermarket.ai.adapter.LlmAdapter;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.CatalogContext;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.CatalogEntry;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.VerifiedProduct;
import com.smartelectronicsupermarket.ai.data.AiInteractionDataAccess;
import com.smartelectronicsupermarket.ai.dto.AiEventRequest;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;
import com.smartelectronicsupermarket.ai.dto.CrossSellRequest;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;

/** Live provider wiring: modes, catalog context, request-wide deadline, quota guard and ledger statuses. */
class AiCrossSellLiveProviderTest {
    private static final UUID ACTOR = UUID.randomUUID(), STORE = UUID.randomUUID(), WAREHOUSE = UUID.randomUUID();
    private static final UUID TV = UUID.randomUUID(), MOUNT = UUID.randomUUID();

    private AiCrossSellDataAccess dataAccess;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        permissions = mock(PermissionChecker.class);
        dataAccess = mock(AiCrossSellDataAccess.class);
        when(permissions.hasPermission(ACTOR, "ai.use", STORE)).thenReturn(true);
        when(dataAccess.warehouseBelongsToStore(WAREHOUSE, STORE)).thenReturn(true);
        when(dataAccess.findProductIdsBySku(anyCollection())).thenReturn(Map.of("DEMO-TV-55", TV));
        when(dataAccess.findCatalogContext(anyCollection(), eq(WAREHOUSE), eq(AiCrossSellService.MAX_CATALOG_OPTIONS)))
                .thenReturn(new CatalogContext(List.of(new CatalogEntry("DEMO-TV-55", "Tivi 55", "Tivi")),
                        List.of(new CatalogEntry("ACC-MNT-VESA", "Giá treo", "Phụ kiện"))));
        when(dataAccess.findSellableProducts(anyCollection(), eq(WAREHOUSE))).thenReturn(List.of(
                new VerifiedProduct(MOUNT, "ACC-MNT-VESA", "Giá treo", new BigDecimal("650000.00"), 10, "Phụ kiện")));
    }

    private CrossSellRequest request() {
        return new CrossSellRequest(STORE.toString(), WAREHOUSE.toString(), null, List.of("DEMO-TV-55"), 4);
    }

    private AiCrossSellService service(OpenAiAdapter openAi, GeminiAdapter gemini) {
        return new AiCrossSellService(openAi, gemini, new AiRuleFallbackEngine(), new AiCacheManager(),
                permissions, dataAccess);
    }

    /** Live adapter whose network call is replaced; key/base are never used for a request. */
    private static class FakeLive extends GeminiLiveAdapter {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<List<CatalogItem>> seenOptions = new AtomicReference<>();
        volatile long sleepMs;
        volatile boolean allow = true;

        FakeLive() {
            super("test-key-not-real", "gemini-test-lite", "https://example.invalid", 60);
        }

        @Override
        public boolean tryAcquireCall() {
            return allow;
        }

        @Override
        public CallResult generateCrossSell(List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
            calls.incrementAndGet();
            seenOptions.set(options);
            if (sleepMs > 0) {
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return new CallResult(List.of(new CrossSellCandidate(options.getFirst().sku(), "Treo tivi gọn gàng")),
                    new LlmCallLog("GEMINI", modelVersion(), 1, 10, 5, true, null));
        }
    }

    private AiCrossSellService liveService(FakeLive live) {
        AiCrossSellService service = service(null, null);
        service.useLiveAdapter(live);
        return service;
    }

    @Test
    void modesDistinguishLiveMockAndUnconfigured() {
        assertEquals(AiCrossSellService.ProviderMode.UNCONFIGURED, service(null, null).providerMode());
        assertEquals("RULE_FALLBACK", service(null, null).getActiveProvider());
        assertEquals(AiCrossSellService.ProviderMode.MOCK,
                service(new OpenAiAdapter(), new GeminiAdapter()).providerMode());
        AiCrossSellService live = liveService(new FakeLive());
        assertEquals(AiCrossSellService.ProviderMode.LIVE, live.providerMode());
        assertEquals("GEMINI", live.getActiveProvider());
    }

    @Test
    void liveProviderReceivesInStockOptionsAndResultIsStillVerified() {
        FakeLive live = new FakeLive();
        var result = liveService(live).getCrossSellRecommendations(ACTOR, request());

        assertEquals("AI", result.source());
        assertEquals(List.of("ACC-MNT-VESA"), result.suggestions().stream().map(s -> s.sku()).toList());
        assertEquals(new BigDecimal("650000.00"), result.suggestions().getFirst().listPrice());
        assertEquals(List.of("ACC-MNT-VESA"),
                live.seenOptions.get().stream().map(LlmAdapter.CatalogItem::sku).toList());
    }

    @Test
    void mockAdaptersNeverAnswerPosRequestsAndReadNoCatalog() {
        var result = service(new OpenAiAdapter(), new GeminiAdapter()).getCrossSellRecommendations(ACTOR, request());
        assertNotEquals("AI", result.source());
        verify(dataAccess, never()).findCatalogContext(anyCollection(), any(), anyInt());
    }

    @Test
    void slowModelIsCutAtTheRequestDeadlineNotAfterAFreshTimeout() {
        FakeLive live = new FakeLive();
        live.sleepMs = 6_000;
        long start = System.nanoTime();
        var result = liveService(live).getCrossSellRecommendations(ACTOR, request());
        long tookMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals("RULE_FALLBACK", result.source());
        assertTrue(tookMs < 2_900, "whole request must finish near the 2500 ms budget, took " + tookMs);
    }

    @Test
    void timeSpentBeforeTheModelCallShrinksTheModelWait() {
        FakeLive live = new FakeLive();
        live.sleepMs = 1_500;
        // The catalog read takes 1.5 s, so only ~1 s is left for a model that needs 1.5 s.
        when(dataAccess.findCatalogContext(anyCollection(), eq(WAREHOUSE), anyInt())).thenAnswer(invocation -> {
            Thread.sleep(1_500);
            return new CatalogContext(List.of(new CatalogEntry("DEMO-TV-55", "Tivi 55", "Tivi")),
                    List.of(new CatalogEntry("ACC-MNT-VESA", "Giá treo", "Phụ kiện")));
        });
        long start = System.nanoTime();
        var result = liveService(live).getCrossSellRecommendations(ACTOR, request());
        long tookMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals("RULE_FALLBACK", result.source());
        assertTrue(tookMs < 2_900, "took " + tookMs);
    }

    @Test
    void quotaGuardFallsBackWithoutCallingTheModel() {
        FakeLive live = new FakeLive();
        live.allow = false;
        var result = liveService(live).getCrossSellRecommendations(ACTOR, request());
        assertEquals("RULE_FALLBACK", result.source());
        assertEquals(0, live.calls.get());
    }

    @Test
    void simulateNeverSpendsLiveQuota() {
        FakeLive live = new FakeLive();
        AiCrossSellService service = liveService(live);
        when(permissions.hasPermission(ACTOR, "ai.use", null)).thenReturn(true);
        var result = service.simulate(ACTOR, "GEMINI", List.of("DEMO-TV-55"));
        assertEquals("RULE_FALLBACK", result.callLog().provider());
        assertEquals(0, live.calls.get());
    }

    @Test
    void ledgerStatusIsReturnedAndUntrackedEventsStoreNothing() {
        AiCrossSellService service = liveService(new FakeLive());
        AiInteractionDataAccess ledger = mock(AiInteractionDataAccess.class);
        service.configureInteractions(ledger, true);
        UUID recommendation = UUID.randomUUID();
        when(ledger.record(ACTOR, STORE, WAREHOUSE, recommendation, "ACCEPTED")).thenReturn("DUPLICATE");

        assertEquals("DUPLICATE", service.recordEvent(ACTOR, new AiEventRequest("accepted", List.of(), null,
                STORE, WAREHOUSE, "AI", recommendation)));
        assertEquals("UNTRACKED", service.recordEvent(ACTOR, new AiEventRequest("SHOWN", List.of("DEMO-TV-55"),
                null, STORE, WAREHOUSE, "AI")));
        verify(ledger, times(1)).record(any(), any(), any(), any(), any());
    }
}
