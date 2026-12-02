package com.smartelectronicsupermarket.ai.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import com.smartelectronicsupermarket.ai.adapter.LlmAdapter.CatalogItem;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Live Gemini adapter against a loopback fake of the generateContent endpoint: no network, no real key. */
class GeminiLiveAdapterTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String KEY = "test-key-not-real";
    private static final List<CatalogItem> CART = List.of(new CatalogItem("DEMO-TV-55", "Tivi 55 inch", "Tivi"));
    private static final List<CatalogItem> OPTIONS = List.of(
            new CatalogItem("ACC-MNT-VESA", "Giá treo VESA", "Phụ kiện"),
            new CatalogItem("ACC-CBL-HDMI21", "Cáp HDMI 2.1", "Phụ kiện"),
            new CatalogItem("ACC-CASE-PHONE", "Ốp lưng điện thoại", "Phụ kiện"));

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private final AtomicReference<String> requestKey = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String reply = "{}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            requestPath.set(exchange.getRequestURI().getPath());
            requestKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private GeminiLiveAdapter live() {
        return new GeminiLiveAdapter(KEY, "gemini-test-lite", base(), 60, HttpClient.newHttpClient());
    }

    private static String modelReply(String suggestionsJson) {
        var root = JSON.createObjectNode();
        root.putArray("candidates").addObject().putObject("content").putArray("parts").addObject()
                .put("text", "{\"suggestions\":" + suggestionsJson + "}");
        root.putObject("usageMetadata").put("promptTokenCount", 210).put("candidatesTokenCount", 40);
        return JSON.writeValueAsString(root);
    }

    @Test
    void liveCallSendsKeyInHeaderAndConstrainsSkusToInStockOptions() {
        reply = modelReply("[{\"sku\":\"ACC-MNT-VESA\",\"reason\":\"Treo tivi gọn gàng\"},"
                + "{\"sku\":\"acc-cbl-hdmi21\",\"reason\":\"Kết nối 4K\"}]");
        GeminiLiveAdapter adapter = live();
        assertTrue(adapter.usesCatalog());
        assertTrue(adapter.isExternalProvider());

        LlmAdapter.CallResult result = adapter.generateCrossSell(CART, OPTIONS, "store");

        assertEquals(List.of("ACC-MNT-VESA", "ACC-CBL-HDMI21"),
                result.candidates().stream().map(CrossSellCandidate::sku).toList());
        assertEquals("/v1beta/models/gemini-test-lite:generateContent", requestPath.get());
        assertEquals(KEY, requestKey.get());
        assertFalse(requestBody.get().contains(KEY), "key must never be sent in the body");
        JsonNode body = JSON.readTree(requestBody.get());
        List<String> enumSkus = new ArrayList<>();
        body.path("generationConfig").path("responseSchema").path("properties").path("suggestions")
                .path("items").path("properties").path("sku").path("enum").forEach(n -> enumSkus.add(n.asString()));
        assertEquals(List.of("ACC-MNT-VESA", "ACC-CBL-HDMI21", "ACC-CASE-PHONE"), enumSkus);
        assertEquals("application/json", body.path("generationConfig").path("responseMimeType").asString());
        assertFalse(requestBody.get().contains("price"), "no price is sent to the model");
        var log = result.callLog();
        assertEquals("GEMINI", log.provider());
        assertEquals("gemini-test-lite", log.modelVersion());
        assertEquals(adapter.modelVersion(), log.modelVersion(), "service provenance check needs a match");
        assertTrue(log.success());
        assertEquals(210, log.promptTokens());
    }

    @Test
    void skuOutsideTheOptionsDuplicatesAndBlankReasonsAreDropped() {
        reply = modelReply("[{\"sku\":\"INVENTED-SKU\",\"reason\":\"bịa\"},{\"sku\":\"DEMO-TV-55\",\"reason\":\"giỏ\"},"
                + "{\"sku\":\"ACC-MNT-VESA\",\"reason\":\"  \"},{\"sku\":\"ACC-CBL-HDMI21\",\"reason\":\"ok\"},"
                + "{\"sku\":\"ACC-CBL-HDMI21\",\"reason\":\"lặp\"}]");
        var result = live().generateCrossSell(CART, OPTIONS, "store");
        assertEquals(List.of(new CrossSellCandidate("ACC-CBL-HDMI21", "ok")), result.candidates());
    }

    @Test
    void longReasonIsTrimmedAndControlCharactersRemoved() {
        reply = modelReply("[{\"sku\":\"ACC-MNT-VESA\",\"reason\":\"a\\u0007b " + "x".repeat(300) + "\"}]");
        String reason = live().generateCrossSell(CART, OPTIONS, "store").candidates().getFirst().reason();
        assertTrue(reason.startsWith("a b "));
        assertEquals(GeminiLiveAdapter.MAX_REASON_LENGTH, reason.length());
    }

    @Test
    void rateLimitAndServerErrorsThrowWithoutLeakingTheKey() {
        status = 429;
        reply = "{\"error\":{\"message\":\"quota " + KEY + "\"}}";
        var error = assertThrows(GeminiLiveAdapter.GeminiCallException.class,
                () -> live().generateCrossSell(CART, OPTIONS, "store"));
        assertFalse(error.getMessage().contains(KEY));
        assertTrue(error.getMessage().contains("HTTP_429"));
    }

    @Test
    void malformedModelOutputThrows() {
        reply = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"not json\"}]}}]}";
        assertThrows(GeminiLiveAdapter.GeminiCallException.class,
                () -> live().generateCrossSell(CART, OPTIONS, "store"));
    }

    @Test
    void noSellableOptionsSkipsTheModelCall() {
        var result = live().generateCrossSell(CART, List.of(), "store");
        assertEquals(List.of(), result.candidates());
        assertEquals("NO_OPTIONS", result.callLog().errorMessage());
        assertEquals(0, calls.get());
    }

    @Test
    void withoutCatalogALiveAdapterNeverGuessesSkus() {
        var result = live().generateCrossSell(List.of("DEMO-TV-55"), "store");
        assertEquals(List.of(), result.candidates());
        assertFalse(result.callLog().success());
        assertEquals(0, calls.get());
    }

    @Test
    void perMinuteLimitStopsCallsBeforeTheQuotaIsExhausted() {
        GeminiLiveAdapter adapter = new GeminiLiveAdapter(KEY, "m", base(), 2, HttpClient.newHttpClient());
        assertTrue(adapter.tryAcquireCall());
        assertTrue(adapter.tryAcquireCall());
        assertFalse(adapter.tryAcquireCall());
        assertThrows(IllegalStateException.class,
                () -> new GeminiLiveAdapter(KEY, "m", base(), 0, HttpClient.newHttpClient()));
    }

    @Test
    void plainHttpIsOnlyAllowedOnLoopbackAndInputsAreValidated() {
        assertThrows(IllegalStateException.class,
                () -> new GeminiLiveAdapter(KEY, "m", "http://example.com", 60, HttpClient.newHttpClient()));
        assertThrows(IllegalStateException.class,
                () -> new GeminiLiveAdapter(KEY, "m", "https://user:pw@example.com", 60, HttpClient.newHttpClient()));
        assertThrows(IllegalStateException.class,
                () -> new GeminiLiveAdapter(KEY, "../evil?x=1", "https://example.com", 60, HttpClient.newHttpClient()));
        assertThrows(IllegalStateException.class,
                () -> new GeminiLiveAdapter(" ", "m", "https://example.com", 60, HttpClient.newHttpClient()));
        assertDoesNotThrow(() -> new GeminiLiveAdapter(KEY, "m", "https://example.com/", 60, HttpClient.newHttpClient()));
    }

    @Test
    void beanExistsOnlyWhenAKeyIsConfigured() {
        assertFalse(beanPresent(""));
        assertFalse(beanPresent("   "));
        assertTrue(beanPresent(KEY));
    }

    private boolean beanPresent(String key) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    java.util.Map.of("sasms.ai.gemini.api-key", key, "sasms.ai.gemini.base-url", base())));
            context.register(GeminiLiveAdapter.class);
            context.refresh();
            return context.getBeanProvider(GeminiLiveAdapter.class).getIfAvailable() != null;
        }
    }
}
