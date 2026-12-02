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
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

/**
 * Live Gemini cross-sell adapter (mode LIVE). The bean exists only when {@code SASMS_AI_GEMINI_API_KEY} is set;
 * without it there is no live adapter and POS uses rule-based suggestions (mode UNCONFIGURED). Mock adapters are
 * separate classes wired only in the local-demo profile ({@link com.smartelectronicsupermarket.ai.MockAiOnly}).
 *
 * <p>The model may only choose among the in-stock products it is given: the response schema lists those SKUs as an
 * enum, every returned SKU is checked again here, and the service verifies price and stock in the database.
 * Only SKU, product name and category are sent. The key is sent only in the {@code x-goog-api-key} header and is
 * never logged. A per-instance limit ({@code sasms.ai.gemini.max-calls-per-minute}) protects the quota.
 */
@Component
@Conditional(GeminiLiveAdapter.KeyConfigured.class)
public class GeminiLiveAdapter implements LlmAdapter {

    private static final Logger log = LoggerFactory.getLogger(GeminiLiveAdapter.class);
    static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    static final int MAX_OPTIONS = 50;
    static final int MAX_SUGGESTIONS = 5;
    static final int MAX_REASON_LENGTH = 160;
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(2300);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String apiKey;
    private final String model;
    private final URI endpoint;
    private final HttpClient httpClient;
    private final int maxCallsPerMinute;
    private final AtomicLong window = new AtomicLong(-1);
    private final AtomicLong callsInWindow = new AtomicLong();

    @Autowired
    public GeminiLiveAdapter(
            @Value("${sasms.ai.gemini.api-key:}") String apiKey,
            @Value("${sasms.ai.gemini.model:gemini-3.5-flash-lite}") String model,
            @Value("${sasms.ai.gemini.base-url:" + DEFAULT_BASE_URL + "}") String baseUrl,
            @Value("${sasms.ai.gemini.max-calls-per-minute:60}") int maxCallsPerMinute) {
        this(apiKey, model, baseUrl, maxCallsPerMinute, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .version(HttpClient.Version.HTTP_1_1)
                .build());
    }

    GeminiLiveAdapter(String apiKey, String model, String baseUrl, int maxCallsPerMinute, HttpClient httpClient) {
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("sasms.ai.gemini.api-key is required for the live Gemini adapter");
        }
        String cleanModel = StringUtils.hasText(model) ? model.strip() : "gemini-3.5-flash-lite";
        if (!cleanModel.matches("[A-Za-z0-9._-]{1,80}")) {
            throw new IllegalStateException("sasms.ai.gemini.model contains unsupported characters");
        }
        if (maxCallsPerMinute < 1) {
            throw new IllegalStateException("sasms.ai.gemini.max-calls-per-minute must be at least 1");
        }
        this.apiKey = apiKey.strip();
        this.model = cleanModel;
        this.endpoint = endpoint(baseUrl, cleanModel);
        this.httpClient = httpClient;
        this.maxCallsPerMinute = maxCallsPerMinute;
        log.info("[GeminiLiveAdapter] LIVE mode, model={}, max_calls_per_minute={}", cleanModel, maxCallsPerMinute);
    }

    /** Creates the bean only when a non-blank key is configured. */
    static final class KeyConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty("sasms.ai.gemini.api-key"));
        }
    }

    @Override
    public String getProviderName() {
        return "GEMINI";
    }

    @Override
    public String modelVersion() {
        return model;
    }

    @Override
    public boolean isExternalProvider() {
        return true;
    }

    @Override
    public boolean usesCatalog() {
        return true;
    }

    /** Fixed one-minute window per instance; over the limit the service falls back to rules without a call. */
    @Override
    public boolean tryAcquireCall() {
        long minute = System.currentTimeMillis() / 60_000L;
        long current = window.get();
        if (current != minute && window.compareAndSet(current, minute)) {
            callsInWindow.set(0);
        }
        return callsInWindow.incrementAndGet() <= maxCallsPerMinute;
    }

    /** Without the warehouse catalog a live model could only invent SKUs; the service then falls back to rules. */
    @Override
    public CallResult generateCrossSell(List<String> skuIds, String storeId) {
        return new CallResult(List.of(), callLog(0, 0, 0, false, "CATALOG_REQUIRED"));
    }

    @Override
    public CallResult generateCrossSell(List<CatalogItem> cart, List<CatalogItem> options, String storeId) {
        Map<String, CatalogItem> allowed = new LinkedHashMap<>();
        for (CatalogItem option : options) {
            if (option != null && StringUtils.hasText(option.sku()) && allowed.size() < MAX_OPTIONS) {
                allowed.putIfAbsent(option.sku().strip().toUpperCase(Locale.ROOT), option);
            }
        }
        if (cart.isEmpty() || allowed.isEmpty()) {
            // Nothing sellable to suggest: do not spend a model call.
            return new CallResult(List.of(), callLog(0, 0, 0, true, "NO_OPTIONS"));
        }

        long start = System.nanoTime();
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(cart, allowed), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw failure(start, "IO_" + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure(start, "INTERRUPTED");
        }
        if (response.statusCode() != 200) {
            // Status only: the error body may echo request details and is not logged.
            throw failure(start, "HTTP_" + response.statusCode());
        }

        List<CrossSellCandidate> result = new ArrayList<>();
        int promptTokens;
        int completionTokens;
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
            throw failure(start, "INVALID_RESPONSE");
        }
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        log.info("[GeminiLiveAdapter] model={} options={} candidates={} took={}ms tokens={}/{}",
                model, allowed.size(), result.size(), durationMs, promptTokens, completionTokens);
        return new CallResult(result, callLog(durationMs, promptTokens, completionTokens, true, null));
    }

    private LlmCallLog callLog(long durationMs, int promptTokens, int completionTokens, boolean success, String error) {
        return new LlmCallLog("GEMINI", model, durationMs, promptTokens, completionTokens, success, error);
    }

    private GeminiCallException failure(long start, String reason) {
        log.warn("[GeminiLiveAdapter] call failed: {} after {}ms", reason, (System.nanoTime() - start) / 1_000_000);
        return new GeminiCallException("Gemini call failed: " + reason);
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

    /** A failed live call; the service treats it as an LLM failure and falls back to rules. */
    public static final class GeminiCallException extends RuntimeException {
        GeminiCallException(String message) {
            super(message);
        }
    }
}
