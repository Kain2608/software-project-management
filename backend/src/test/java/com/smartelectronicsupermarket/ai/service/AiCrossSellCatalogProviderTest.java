package com.smartelectronicsupermarket.ai.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.LlmAdapter;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.CatalogContext;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.CatalogEntry;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.VerifiedProduct;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;
import com.smartelectronicsupermarket.ai.dto.CrossSellRequest;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;

/** A live (catalog-aware) model gets the warehouse's in-stock options; the provider comes from configuration. */
class AiCrossSellCatalogProviderTest {
    private static final UUID ACTOR = UUID.randomUUID(), STORE = UUID.randomUUID(), WAREHOUSE = UUID.randomUUID();
    private static final UUID TV = UUID.randomUUID(), MOUNT = UUID.randomUUID();

    private AiCrossSellDataAccess dataAccess;
    private PermissionChecker permissions;
    private final AtomicReference<List<LlmAdapter.CatalogItem>> seenOptions = new AtomicReference<>();
    private final AtomicReference<List<LlmAdapter.CatalogItem>> seenCart = new AtomicReference<>();

    /** Stands in for the live Gemini adapter: catalog-aware, picks the first option. */
    private final LlmAdapter catalogAware = new LlmAdapter() {
        @Override public String getProviderName() { return "GEMINI"; }
        @Override public boolean usesCatalog() { return true; }
        @Override public List<CrossSellCandidate> generateCrossSell(List<String> skuIds, String storeId) {
            fail("a catalog-aware adapter must receive the catalog");
            return List.of();
        }
        @Override public List<CrossSellCandidate> generateCrossSell(
                List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
            seenCart.set(cart);
            seenOptions.set(options);
            return List.of(new CrossSellCandidate(options.getFirst().sku(), "Treo tivi gọn gàng"));
        }
        @Override public LlmCallLog getLastCallLog() {
            return new LlmCallLog("GEMINI", "gemini-test-lite", 1, 0, 0, true, null);
        }
    };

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

    @Test
    void catalogAwareProviderReceivesInStockOptionsAndResultIsStillVerified() {
        // The catalog-aware stand-in is the active adapter through the default (OPENAI) slot.
        var live = new AiCrossSellService(new OpenAiAdapterDelegate(catalogAware), new GeminiAdapter(),
                new AiRuleFallbackEngine(), new AiCacheManager(), permissions, dataAccess);

        var result = live.getCrossSellRecommendations(ACTOR, request());

        assertEquals("AI", result.source());
        assertEquals(List.of("ACC-MNT-VESA"), result.suggestions().stream().map(s -> s.sku()).toList());
        assertEquals(new BigDecimal("650000.00"), result.suggestions().getFirst().listPrice());
        assertEquals("DEMO-TV-55", seenCart.get().getFirst().sku());
        assertEquals(List.of("ACC-MNT-VESA"), seenOptions.get().stream().map(LlmAdapter.CatalogItem::sku).toList());
        verify(dataAccess).findCatalogContext(anyCollection(), eq(WAREHOUSE), eq(AiCrossSellService.MAX_CATALOG_OPTIONS));
    }

    @Test
    void simulatedProvidersDoNotReadTheCatalog() {
        var service = new AiCrossSellService(new OpenAiAdapter(), new GeminiAdapter(), new AiRuleFallbackEngine(),
                new AiCacheManager(), permissions, dataAccess);
        service.getCrossSellRecommendations(ACTOR, request());
        verify(dataAccess, never()).findCatalogContext(anyCollection(), any(), anyInt());
    }

    @Test
    void unconfiguredGeminiFallsBackToRulesInsteadOfPretendingToBeAi() {
        var service = new AiCrossSellService(new OpenAiAdapter(),
                new GeminiAdapter("", "gemini-test-lite", "https://example.com"),
                new AiRuleFallbackEngine(), new AiCacheManager(), permissions, dataAccess);
        service.configureProvider("GEMINI");
        when(dataAccess.findSellableProducts(anyCollection(), eq(WAREHOUSE))).thenReturn(List.of(
                new VerifiedProduct(MOUNT, "ACC-DEF-MNT", "Khung treo", new BigDecimal("500000.00"), 3, "Phụ kiện")));
        var result = service.getCrossSellRecommendations(ACTOR, request());
        assertEquals("RULE_FALLBACK", result.source());
        assertEquals("GEMINI", service.getActiveProvider());
        assertTrue(service.isGeminiWithoutKey());
    }

    @Test
    void defaultProviderIsGeminiSoOnlyTheKeyHasToBeSet() throws Exception {
        var method = AiCrossSellService.class.getMethod("configureProvider", String.class);
        var value = method.getParameters()[0].getAnnotation(org.springframework.beans.factory.annotation.Value.class);
        assertEquals("${sasms.ai.provider:GEMINI}", value.value());
        var properties = new java.util.Properties();
        try (var in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        }
        assertEquals("${SASMS_AI_PROVIDER:GEMINI}", properties.getProperty("sasms.ai.provider"));
    }

    @Test
    void configuredGeminiWithKeyIsNotReportedAsMissingKey() {
        var service = new AiCrossSellService(new OpenAiAdapter(),
                new GeminiAdapter("k", "gemini-test-lite", "https://example.com"),
                new AiRuleFallbackEngine(), new AiCacheManager(), permissions, dataAccess);
        service.configureProvider("GEMINI");
        assertFalse(service.isGeminiWithoutKey());
        service.configureProvider("OPENAI");
        assertFalse(service.isGeminiWithoutKey());
    }

    @Test
    void providerConfigurationAcceptsOnlyKnownValues() {
        var service = new AiCrossSellService(new OpenAiAdapter(), new GeminiAdapter(), new AiRuleFallbackEngine(),
                new AiCacheManager(), permissions, dataAccess);
        assertEquals("OPENAI", service.getActiveProvider());
        service.configureProvider(" gemini ");
        assertEquals("GEMINI", service.getActiveProvider());
        assertThrows(IllegalStateException.class, () -> service.configureProvider("CLAUDE"));
        assertThrows(IllegalStateException.class, () -> service.configureProvider(""));
    }

    /** OpenAiAdapter is a concrete class in the service constructor; delegate it to the stand-in. */
    private static final class OpenAiAdapterDelegate extends OpenAiAdapter {
        private final LlmAdapter delegate;
        OpenAiAdapterDelegate(LlmAdapter delegate) { this.delegate = delegate; }
        @Override public String getProviderName() { return delegate.getProviderName(); }
        @Override public boolean usesCatalog() { return delegate.usesCatalog(); }
        @Override public List<CrossSellCandidate> generateCrossSell(List<String> skuIds, String storeId) {
            return delegate.generateCrossSell(skuIds, storeId);
        }
        @Override public List<CrossSellCandidate> generateCrossSell(
                List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
            return delegate.generateCrossSell(cart, options, storeId);
        }
        @Override public LlmCallLog getLastCallLog() { return delegate.getLastCallLog(); }
    }
}
