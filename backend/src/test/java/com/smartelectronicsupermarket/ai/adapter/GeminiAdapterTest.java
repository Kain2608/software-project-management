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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Live Gemini adapter against a loopback fake of the generateContent endpoint: no network, no real key. */
class GeminiAdapterTest {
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

    private GeminiAdapter live() {
        return new GeminiAdapter(KEY, "gemini-test-lite", "http://127.0.0.1:" + server.getAddress().getPort(),
                HttpClient.newHttpClient());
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
        GeminiAdapter adapter = live();
        assertTrue(adapter.usesCatalog());

        List<CrossSellCandidate> result = adapter.generateCrossSell(CART, OPTIONS, "store");

        assertEquals(List.of("ACC-MNT-VESA", "ACC-CBL-HDMI21"), result.stream().map(CrossSellCandidate::sku).toList());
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
        var log = adapter.getLastCallLog();
        assertEquals("gemini-test-lite", log.modelVersion());
        assertTrue(log.success());
        assertEquals(210, log.promptTokens());
    }

    @Test
    void skuOutsideTheOptionsDuplicatesAndBlankReasonsAreDropped() {
        reply = modelReply("[{\"sku\":\"INVENTED-SKU\",\"reason\":\"bịa\"},{\"sku\":\"DEMO-TV-55\",\"reason\":\"giỏ\"},"
                + "{\"sku\":\"ACC-MNT-VESA\",\"reason\":\"  \"},{\"sku\":\"ACC-CBL-HDMI21\",\"reason\":\"ok\"},"
                + "{\"sku\":\"ACC-CBL-HDMI21\",\"reason\":\"lặp\"}]");
        List<CrossSellCandidate> result = live().generateCrossSell(CART, OPTIONS, "store");
        assertEquals(List.of(new CrossSellCandidate("ACC-CBL-HDMI21", "ok")), result);
    }

    @Test
    void longReasonIsTrimmedAndControlCharactersRemoved() {
        reply = modelReply("[{\"sku\":\"ACC-MNT-VESA\",\"reason\":\"a\\u0007b " + "x".repeat(300) + "\"}]");
        String reason = live().generateCrossSell(CART, OPTIONS, "store").getFirst().reason();
        assertTrue(reason.startsWith("a b "));
        assertEquals(GeminiAdapter.MAX_REASON_LENGTH, reason.length());
    }

    @Test
    void rateLimitAndServerErrorsThrowSoTheServiceFallsBack() {
        status = 429;
        reply = "{\"error\":{\"message\":\"quota " + KEY + "\"}}";
        GeminiAdapter adapter = live();
        var error = assertThrows(GeminiAdapter.GeminiCallException.class,
                () -> adapter.generateCrossSell(CART, OPTIONS, "store"));
        assertFalse(error.getMessage().contains(KEY));
        assertEquals("HTTP_429", adapter.getLastCallLog().errorMessage());
        assertFalse(adapter.getLastCallLog().success());
    }

    @Test
    void malformedModelOutputThrows() {
        reply = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"not json\"}]}}]}";
        assertThrows(GeminiAdapter.GeminiCallException.class, () -> live().generateCrossSell(CART, OPTIONS, "store"));
    }

    @Test
    void noSellableOptionsSkipsTheModelCall() {
        assertEquals(List.of(), live().generateCrossSell(CART, List.of(), "store"));
        assertEquals(0, calls.get());
    }

    @Test
    void withoutCatalogALiveAdapterNeverGuessesSkus() {
        assertEquals(List.of(), live().generateCrossSell(List.of("DEMO-TV-55"), "store"));
        assertEquals(0, calls.get());
    }

    @Test
    void missingKeyIsUnconfiguredAndNeverCallsTheNetwork() {
        GeminiAdapter adapter = new GeminiAdapter(" ", "gemini-test-lite",
                "http://127.0.0.1:" + server.getAddress().getPort(), HttpClient.newHttpClient());
        assertEquals(GeminiAdapter.Mode.UNCONFIGURED, adapter.mode());
        assertFalse(adapter.usesCatalog());
        assertEquals(List.of(), adapter.generateCrossSell(CART, OPTIONS, "store"));
        assertEquals(GeminiAdapter.UNCONFIGURED_MODEL_NAME, adapter.getLastCallLog().modelVersion());
        assertEquals(0, calls.get());
    }

    @Test
    void plainHttpIsOnlyAllowedOnLoopbackAndModelNameIsValidated() {
        assertThrows(IllegalStateException.class,
                () -> new GeminiAdapter(KEY, "m", "http://example.com", HttpClient.newHttpClient()));
        assertThrows(IllegalStateException.class,
                () -> new GeminiAdapter(KEY, "m", "https://user:pw@example.com", HttpClient.newHttpClient()));
        assertThrows(IllegalStateException.class,
                () -> new GeminiAdapter(KEY, "../evil?x=1", "https://example.com", HttpClient.newHttpClient()));
        assertDoesNotThrow(() -> new GeminiAdapter(KEY, "m", "https://example.com/", HttpClient.newHttpClient()));
    }

    @Test
    void simulatedAdapterKeepsTheMockModelName() {
        GeminiAdapter adapter = new GeminiAdapter();
        assertFalse(adapter.usesCatalog());
        assertFalse(adapter.generateCrossSell(List.of("DEMO-TV-55"), "s").isEmpty());
        assertEquals("mock-gemini-2.5-flash", adapter.getLastCallLog().modelVersion());
    }
}
