package com.smartelectronicsupermarket.ai.adapter;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

/**
 * Gemini cross-sell adapter.
 *
 * <ul>
 *   <li><b>LIVE</b> (Spring bean with {@code SASMS_AI_GEMINI_API_KEY} set): calls the Gemini API. The model may only
 *   choose among the in-stock products it is given; the response schema lists those SKUs as an enum and every
 *   returned SKU is checked again here and against the database by the service.</li>
 *   <li><b>UNCONFIGURED</b> (Spring bean without a key): returns no candidates, so the service falls back to rules.
 *   It never pretends to be AI.</li>
 *   <li><b>SIMULATED</b> ({@code new GeminiAdapter()}, tests and the diagnostic simulator): fixed candidates, recorded
 *   as {@code mock-gemini-2.5-flash}.</li>
 * </ul>
 * The API key is sent only in the {@code x-goog-api-key} header and is never logged or stored in the call log.
 */
@Component
@MockAiOnly
public class GeminiAdapter implements LlmAdapter {

    private static final Logger log = LoggerFactory.getLogger(GeminiAdapter.class);
    // Simulated adapter: no network call is made, so the recorded model_version must say so.
    static final String MOCK_MODEL_NAME = "mock-gemini-2.5-flash";
    static final String UNCONFIGURED_MODEL_NAME = "gemini-unconfigured";
    static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    static final int MAX_OPTIONS = 50;
    static final int MAX_SUGGESTIONS = 5;
    static final int MAX_REASON_LENGTH = 160;
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(2300);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    enum Mode { LIVE, UNCONFIGURED, SIMULATED }

    private final Mode mode;
    private final String apiKey;
    private final String model;
    private final URI endpoint;
    private final HttpClient httpClient;
    private final AtomicReference<LlmCallLog> lastCallLog;

    /** Simulated adapter for tests and the offline simulator. */
    public GeminiAdapter() {
        this.mode = Mode.SIMULATED;
        this.apiKey = null;
        this.model = MOCK_MODEL_NAME;
        this.endpoint = null;
        this.httpClient = null;
        this.lastCallLog = new AtomicReference<>(new LlmCallLog("GEMINI", MOCK_MODEL_NAME, 0, 0, 0, true, null));
    }

    @Autowired
    public GeminiAdapter(
            @Value("${sasms.ai.gemini.api-key:}") String apiKey,
            @Value("${sasms.ai.gemini.model:gemini-3.5-flash-lite}") String model,
            @Value("${sasms.ai.gemini.base-url:" + DEFAULT_BASE_URL + "}") String baseUrl) {
        this(apiKey, model, baseUrl, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .version(HttpClient.Version.HTTP_1_1)
                .build());
    }

    GeminiAdapter(String apiKey, String model, String baseUrl, HttpClient httpClient) {
        String cleanModel = StringUtils.hasText(model) ? model.strip() : "gemini-3.5-flash-lite";
        if (!cleanModel.matches("[A-Za-z0-9._-]{1,80}")) {
            throw new IllegalStateException("sasms.ai.gemini.model contains unsupported characters");
        }
        if (StringUtils.hasText(apiKey)) {
            this.mode = Mode.LIVE;
            this.apiKey = apiKey.strip();
            this.model = cleanModel;
            this.endpoint = endpoint(baseUrl, cleanModel);
            this.httpClient = httpClient;
            log.info("[GeminiAdapter] LIVE mode, model={}", cleanModel);
        } else {
            this.mode = Mode.UNCONFIGURED;
            this.apiKey = null;
            this.model = UNCONFIGURED_MODEL_NAME;
            this.endpoint = null;
            this.httpClient = null;
        }
        this.lastCallLog = new AtomicReference<>(new LlmCallLog("GEMINI", this.model, 0, 0, 0, true, null));
    }

    Mode mode() {
        return mode;
    }

    /** True for the Spring bean when no API key is set: it never calls the network and returns nothing. */
    public boolean isUnconfigured() {
        return mode == Mode.UNCONFIGURED;
    }

    @Override
    public String getProviderName() {
        return "GEMINI";
    }

    @Override
    public boolean usesCatalog() {
        return mode == Mode.LIVE;
    }

    @Override
    public List<CrossSellCandidate> generateCrossSell(List<String> skuIds, String storeId) {
        if (mode == Mode.SIMULATED) {
            return simulated(skuIds);
        }
        // Without the warehouse catalog a live model could only invent SKUs; let the service fall back to rules.
        lastCallLog.set(new LlmCallLog("GEMINI", model, 0, 0, 0, false,
                mode == Mode.LIVE ? "CATALOG_REQUIRED" : "NOT_CONFIGURED"));
        return List.of();
    }

    @Override
    public List<CrossSellCandidate> generateCrossSell(
            List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
        if (mode == Mode.SIMULATED) {
            return simulated(cart.stream().map(CatalogItem::sku).toList());
        }
        if (mode == Mode.UNCONFIGURED) {
            lastCallLog.set(new LlmCallLog("GEMINI", model, 0, 0, 0, false, "NOT_CONFIGURED"));
            return List.of();
        }
        Map<String, CatalogItem> allowed = new LinkedHashMap<>();
        for (CatalogItem option : options) {
            if (option != null && StringUtils.hasText(option.sku()) && allowed.size() < MAX_OPTIONS) {
                allowed.putIfAbsent(option.sku().strip().toUpperCase(Locale.ROOT), option);
            }
        }
        if (cart.isEmpty() || allowed.isEmpty()) {
            // Nothing sellable to suggest: do not spend a model call.
            lastCallLog.set(new LlmCallLog("GEMINI", model, 0, 0, 0, true, "NO_OPTIONS"));
            return List.of();
        }

        long start = System.nanoTime();
        String body = requestBody(cart, allowed);
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            fail(start, "IO_" + e.getClass().getSimpleName());
            throw new GeminiCallException("Gemini call failed: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(start, "INTERRUPTED");
            throw new GeminiCallException("Gemini call interrupted");
        }
        if (response.statusCode() != 200) {
            // Status only: the error body may echo request details and is not logged.
            fail(start, "HTTP_" + response.statusCode());
            throw new GeminiCallException("Gemini returned HTTP " + response.statusCode());
        }

        List<CrossSellCandidate> result = new ArrayList<>();
        int promptTokens = 0;
        int completionTokens = 0;
        try {
            JsonNode root = JSON.readTree(response.body());
            promptTokens = root.path("usageMetadata").path("promptTokenCount").asInt(0);
            completionTokens = root.path("usageMetadata").path("candidatesTokenCount").asInt(0);
            StringBuilder text = new StringBuilder();
            for (JsonNode part : root.path("candidates").path(0).path("content").path("parts")) {
                if (!part.path("thought").asBoolean(false)) {
                    text.append(part.path("text").asString(""));
                }
            }
            JsonNode suggestions = JSON.readTree(text.toString()).path("suggestions");
            Set<String> seen = new LinkedHashSet<>();
            for (JsonNode suggestion : suggestions) {
                String sku = suggestion.path("sku").asString("").strip().toUpperCase(Locale.ROOT);
                String reason = cleanReason(suggestion.path("reason").asString(""));
                // Defence in depth: the schema enum already limits SKUs, but never trust model output.
                if (allowed.containsKey(sku) && !reason.isEmpty() && seen.add(sku)) {
                    result.add(new CrossSellCandidate(sku, reason));
                }
                if (result.size() >= MAX_SUGGESTIONS) {
                    break;
                }
            }
        } catch (JacksonException | IllegalArgumentException e) {
            fail(start, "INVALID_RESPONSE");
            throw new GeminiCallException("Gemini response could not be parsed");
        }
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        lastCallLog.set(new LlmCallLog("GEMINI", model, durationMs, promptTokens, completionTokens, true, null));
        log.info("[GeminiAdapter] model={} options={} candidates={} took={}ms tokens={}/{}",
                model, allowed.size(), result.size(), durationMs, promptTokens, completionTokens);
        return result;
    }

    @Override
    public LlmCallLog getLastCallLog() {
        return lastCallLog.get();
    }

    private void fail(long start, String reason) {
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        lastCallLog.set(new LlmCallLog("GEMINI", model, durationMs, 0, 0, false, reason));
        log.warn("[GeminiAdapter] call failed: {} after {}ms", reason, durationMs);
    }

    static String requestBody(List<CatalogItem> cart, Map<String, CatalogItem> allowed) {
        ObjectNode root = JSON.createObjectNode();
        root.putObject("systemInstruction").putArray("parts").addObject().put("text", """
                Bạn là trợ lý bán kèm tại quầy POS của siêu thị điện máy.
                Chỉ chọn sản phẩm trong danh sách "options" được cung cấp, tối đa %d sản phẩm, phù hợp nhất để dùng \
                kèm với các sản phẩm trong giỏ. Không chọn sản phẩm không liên quan. Nếu không có sản phẩm phù hợp, \
                trả về danh sách rỗng. Lý do viết bằng tiếng Việt, một câu ngắn (tối đa 20 từ), không nêu giá, \
                không hứa khuyến mãi, không bịa thông số.""".formatted(MAX_SUGGESTIONS));

        ObjectNode payload = JSON.createObjectNode();
        ArrayNode cartNode = payload.putArray("cart");
        for (CatalogItem item : cart) {
            cartNode.addObject().put("sku", item.sku()).put("name", item.name()).put("category", item.category());
        }
        ArrayNode optionsNode = payload.putArray("options");
        for (CatalogItem item : allowed.values()) {
            optionsNode.addObject().put("sku", item.sku()).put("name", item.name()).put("category", item.category());
        }
        root.putArray("contents").addObject().put("role", "user").putArray("parts").addObject()
                .put("text", JSON.writeValueAsString(payload));

        ObjectNode config = root.putObject("generationConfig");
        config.put("temperature", 0.2);
        config.put("maxOutputTokens", 512);
        config.put("responseMimeType", "application/json");
        ObjectNode schema = config.putObject("responseSchema");
        schema.put("type", "OBJECT");
        ObjectNode suggestions = schema.putObject("properties").putObject("suggestions");
        suggestions.put("type", "ARRAY");
        suggestions.put("maxItems", MAX_SUGGESTIONS);
        ObjectNode item = suggestions.putObject("items");
        item.put("type", "OBJECT");
        ObjectNode properties = item.putObject("properties");
        ObjectNode sku = properties.putObject("sku");
        sku.put("type", "STRING");
        ArrayNode skuEnum = sku.putArray("enum");
        allowed.keySet().forEach(skuEnum::add);
        properties.putObject("reason").put("type", "STRING");
        item.putArray("required").add("sku").add("reason");
        schema.putArray("required").add("suggestions");
        return JSON.writeValueAsString(root);
    }

    static String cleanReason(String raw) {
        String text = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").strip();
        return text.length() > MAX_REASON_LENGTH ? text.substring(0, MAX_REASON_LENGTH).strip() : text;
    }

    private static URI endpoint(String baseUrl, String model) {
        String base = StringUtils.hasText(baseUrl) ? baseUrl.strip() : DEFAULT_BASE_URL;
        try {
            URI uri = new URI(base);
            String host = uri.getHost();
            boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            boolean secure = "https".equalsIgnoreCase(uri.getScheme())
                    || ("http".equalsIgnoreCase(uri.getScheme()) && loopback);
            if (host == null || !secure || uri.getRawUserInfo() != null || uri.getRawQuery() != null) {
                throw new IllegalStateException(
                        "sasms.ai.gemini.base-url requires HTTPS (HTTP only on loopback), without credentials or query");
            }
            String path = uri.getPath() == null ? "" : uri.getPath().replaceAll("/+$", "");
            return new URI(uri.getScheme(), null, host, uri.getPort(),
                    path + "/v1beta/models/" + model + ":generateContent", null, null);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("sasms.ai.gemini.base-url is not a valid URI");
        }
    }

    private List<CrossSellCandidate> simulated(List<String> skuIds) {
        long start = System.currentTimeMillis();
        List<CrossSellCandidate> items = new ArrayList<>();
        for (String sku : skuIds) {
            String upper = sku.toUpperCase(Locale.ROOT);
            if (upper.contains("IP") || upper.contains("PHONE") || upper.contains("SS") || upper.contains("SMART")) {
                items.add(new CrossSellCandidate("ACC-SCR-GLASS",
                        "Kính cường lực 9H bảo vệ chống trầy xước va đập tối ưu"));
                items.add(new CrossSellCandidate("ACC-CHG-20W",
                        "Củ sạc Type-C chuẩn sạc nhanh Power Delivery 20W"));
                items.add(new CrossSellCandidate("AUD-TWS-PRO",
                        "Tai nghe không dây Bluetooth TWS chống ồn chủ động ANC"));
            } else if (upper.contains("TV") || upper.contains("OLED") || upper.contains("QLED")) {
                items.add(new CrossSellCandidate("ACC-MNT-TILT",
                        "Giá treo tivi thông minh điều chỉnh góc nghiêng chống chói"));
                items.add(new CrossSellCandidate("ACC-CBL-HDMI21",
                        "Cáp HDMI 2.1 siêu tốc hỗ trợ 4K 120Hz mượt mà"));
                items.add(new CrossSellCandidate("ACC-SOC-SURGE",
                        "Ổ cắm điện đa năng chống sét lan truyền bảo vệ bo mạch"));
            } else {
                items.add(new CrossSellCandidate("ACC-GEN-ESSENTIAL",
                        "Phụ kiện thiết yếu tương thích chuẩn SASMS"));
            }
        }
        long duration = System.currentTimeMillis() - start;
        int promptTokens = 290 + (skuIds.size() * 40);
        int completionTokens = items.size() * 26;
        lastCallLog.set(new LlmCallLog("GEMINI", MOCK_MODEL_NAME, duration, promptTokens, completionTokens, true, null));
        log.info("[GeminiAdapter] SIMULATED generation: {} candidates", items.size());
        return items;
    }

    /** A failed live call; the service treats it as an LLM failure and falls back to rules. */
    public static final class GeminiCallException extends RuntimeException {
        GeminiCallException(String message) {
            super(message);
        }
    }
}
