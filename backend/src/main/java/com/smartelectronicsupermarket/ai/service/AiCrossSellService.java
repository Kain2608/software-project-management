package com.smartelectronicsupermarket.ai.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.LlmAdapter;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess;
import com.smartelectronicsupermarket.ai.data.AiInteractionDataAccess;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess.VerifiedProduct;
import com.smartelectronicsupermarket.ai.data.AiEventRecorder;
import com.smartelectronicsupermarket.ai.data.AiRecommendationRecorder;
import com.smartelectronicsupermarket.ai.dto.CartItemInput;
import com.smartelectronicsupermarket.ai.dto.AiEventRequest;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;
import com.smartelectronicsupermarket.ai.dto.CrossSellItem;
import com.smartelectronicsupermarket.ai.dto.CrossSellRequest;
import com.smartelectronicsupermarket.ai.dto.CrossSellResult;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;

@Service
public class AiCrossSellService {

    private static final Logger log = LoggerFactory.getLogger(AiCrossSellService.class);
    private static final long TIMEOUT_LIMIT_MS = 2500L; // BR-09: 2500ms hard limit
    static final String AI_USE_PERMISSION = "ai.use";

    /** D52 v2 section 2.1: main devices (serial tracked) by category; everything else is quantity-based. */
    private static final Set<String> SERIALIZED_CATEGORIES = Set.of(
            "SMARTPHONE", "LAPTOP", "TELEVISION", "WASHING_MACHINE", "REFRIGERATOR", "AIR_CONDITIONER");

    private final OpenAiAdapter openAiAdapter;
    private final GeminiAdapter geminiAdapter;
    private final AiRuleFallbackEngine ruleFallbackEngine;
    private final AiCacheManager cacheManager;
    private final PermissionChecker permissionChecker;
    private final AiCrossSellDataAccess dataAccess;

    static final String RULES_VERSION = "v1.0";
    private static final int LLM_MAX_CONCURRENT_CALLS = 64;
    /** Upper bound of in-stock products described to a live model per request (prompt size and cost). */
    static final int MAX_CATALOG_OPTIONS = 50;

    private final AiCircuitBreaker circuitBreaker;
    private final AtomicInteger threadCounter = new AtomicInteger();
    private final AiSingleFlight<LlmOutcome> singleFlight = new AiSingleFlight<>();
    /** Bulkhead for LLM calls; saturation is treated as an LLM failure, never as a POS error. */
    private final ThreadPoolExecutor llmExecutor = new ThreadPoolExecutor(
            0, LLM_MAX_CONCURRENT_CALLS, 30L, TimeUnit.SECONDS, new SynchronousQueue<>(),
            runnable -> {
                Thread thread = new Thread(runnable, "ai-llm-" + threadCounter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
    private static final int MAX_RECORDED_ROWS = 100;
    private volatile AiRecommendationRecorder recorder = AiRecommendationRecorder.NOOP;
    private volatile AiEventRecorder eventRecorder;
    /** Single writer, bounded queue: audit rows are best effort and must never back-pressure the POS. */
    private final ThreadPoolExecutor recordExecutor = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new java.util.concurrent.ArrayBlockingQueue<>(256), runnable -> {
                Thread thread = new Thread(runnable, "ai-recommendation-writer");
                thread.setDaemon(true);
                return thread;
            });
    /** OPENAI or GEMINI. Spring sets it from sasms.ai.provider (default GEMINI); "OPENAI" only applies to
     *  instances built directly in tests without configureProvider. */
    private volatile String activeProvider = "OPENAI";

    @Autowired
    public AiCrossSellService(
            java.util.Optional<OpenAiAdapter> openAiAdapter,
            java.util.Optional<GeminiAdapter> geminiAdapter,
            AiRuleFallbackEngine ruleFallbackEngine,
            AiCacheManager cacheManager,
            PermissionChecker permissionChecker,
            AiCrossSellDataAccess dataAccess) {
        this(openAiAdapter.orElse(null), geminiAdapter.orElse(null), ruleFallbackEngine, cacheManager, permissionChecker, dataAccess,
                new AiCircuitBreaker());
    }

    public AiCrossSellService(
            OpenAiAdapter openAiAdapter, GeminiAdapter geminiAdapter, AiRuleFallbackEngine ruleFallbackEngine,
            AiCacheManager cacheManager, PermissionChecker permissionChecker, AiCrossSellDataAccess dataAccess) {
        this(openAiAdapter, geminiAdapter, ruleFallbackEngine, cacheManager, permissionChecker, dataAccess, new AiCircuitBreaker());
    }

    public AiCrossSellService(
            OpenAiAdapter openAiAdapter,
            GeminiAdapter geminiAdapter,
            AiRuleFallbackEngine ruleFallbackEngine,
            AiCacheManager cacheManager,
            PermissionChecker permissionChecker,
            AiCrossSellDataAccess dataAccess,
            AiCircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
        this.openAiAdapter = openAiAdapter;
        this.geminiAdapter = geminiAdapter;
        this.ruleFallbackEngine = ruleFallbackEngine;
        this.cacheManager = cacheManager;
        this.permissionChecker = permissionChecker;
        this.dataAccess = dataAccess;
    }

    public CrossSellResult getCrossSellRecommendations(UUID actorId, CrossSellRequest request) {
        long startTime = System.currentTimeMillis();
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }

        // 1. Validate shape (400)
        UUID storeId = parseUuid(request.storeId(), "store_id");
        UUID warehouseId = parseUuid(request.warehouseId(), "warehouse_id");
        List<String> cartSkus = request.getEffectiveSkuIds();
        if (cartSkus.isEmpty()) {
            throw new IllegalArgumentException("Request must contain at least 1 valid SKU");
        }
        if (cartSkus.size() > CrossSellRequest.MAX_CART_SKUS) {
            throw new IllegalArgumentException("Too many cart SKUs");
        }
        Map<String, UUID> declaredProductIds = declaredProductIds(request);

        // 2. ai.use within store scope, then warehouse must belong to that store (403)
        if (!permissionChecker.hasPermission(actorId, AI_USE_PERMISSION, storeId)) {
            throw new AiScopeDeniedException("ai.use is not granted for the requested store");
        }
        if (!dataAccess.warehouseBelongsToStore(warehouseId, storeId)) {
            throw new AiScopeDeniedException("warehouse does not belong to the requested store");
        }

        // 3. Cart SKUs (and any declared product_id) must exist in the catalog (422)
        Map<String, UUID> cartProducts = dataAccess.findProductIdsBySku(cartSkus);
        for (String sku : cartSkus) {
            UUID actual = cartProducts.get(sku);
            if (actual == null) {
                throw new AiSkuNotFoundException("SKU not found: " + sku);
            }
            UUID declared = declaredProductIds.get(sku);
            if (declared != null && !declared.equals(actual)) {
                throw new AiSkuNotFoundException("product_id does not match SKU: " + sku);
            }
        }

        // 4. Candidate SKUs (cache -> AI -> rule fallback). Never prices or stock.
        LlmAdapter adapter = currentAdapter();
        String cacheKey = null;
        String source = "RULE_FALLBACK";
        String fallbackReason = "NO_EXTERNAL_PROVIDER";
        List<CrossSellCandidate> candidates;
        if (cached != null && !cached.isEmpty()) {
            candidates = cached;
            source = "CACHE";
        } else {
            // Concurrent misses for the same key share one model call (single-flight), then fall back together.
            LlmOutcome outcome = singleFlight.run(cacheKey,
                    () -> lead(adapter, cacheKey, cartSkus, storeId, warehouseId),
                    new LlmOutcome(null, "LLM_TIMEOUT_EXCEEDED_2500MS"), TIMEOUT_LIMIT_MS + 500);
            if (outcome.candidates() != null && !outcome.candidates().isEmpty()) {
                candidates = outcome.candidates();
                source = outcome.fromCache() ? "CACHE" : "AI";
            } else {
                LlmOutcome outcome = singleFlight.run(key, () -> lead(adapter, key, cartSkus, storeId),
                        new LlmOutcome(null, "LLM_TIMEOUT_EXCEEDED_2500MS"), TIMEOUT_LIMIT_MS + 500);
                if (outcome.candidates() != null && !outcome.candidates().isEmpty()) {
                    candidates = outcome.candidates();
                    source = outcome.fromCache() ? "CACHE" : "AI";
                    fallbackReason = "NONE";
                    cacheCandidatesAfterVerify = !outcome.fromCache();
                } else {
                    candidates = ruleFallbackEngine.generateFallbackCandidates(cartSkus);
                    fallbackReason = outcome.reason();
                }
            }
        } else {
            candidates = ruleFallbackEngine.generateFallbackCandidates(cartSkus);
        }

        // 5. Verify against the database; drop anything unknown, inactive, out of stock or already in cart.
        List<CrossSellItem> verified = verify(candidates, cartSkus, warehouseId, request.limit());
        if (cacheCandidatesAfterVerify && !verified.isEmpty()) {
            cacheManager.put(cacheKey, candidates);
        }
        if (verified.isEmpty() && !"RULE_FALLBACK".equals(source)) {
            verified = verify(ruleFallbackEngine.generateFallbackCandidates(cartSkus), cartSkus, warehouseId,
                    request.limit());
            if (!verified.isEmpty()) {
                source = "RULE_FALLBACK";
                fallbackReason = "AI_CANDIDATES_UNAVAILABLE";
            }
        }
        if (verified.isEmpty()) {
            verified = verifyCatalogFallback(cartSkus, warehouseId, request.limit());
            if (!verified.isEmpty()) {
                source = "RULE_FALLBACK";
                if ("NONE".equals(fallbackReason)) {
                    fallbackReason = "RULE_CATALOG_MATCH";
                }
            }
        }

        recordAsync(cartProducts, verified, source, adapter);

        long tookMs = System.currentTimeMillis() - startTime;
        // Audit line for D55 section 8 / S2-08 evidence: source, latency, fallback reason; no PII or secrets.
        log.info("[AI-AUDIT] source={} latency_ms={} suggestions={} fallback_reason={} provider={} breaker={}",
                source, tookMs, verified.size(), fallbackReason, ("RULE_FALLBACK".equals(source) ? "RULE_FALLBACK" : adapter.getProviderName()), circuitBreaker.state());
        Map<UUID, UUID> issued = Map.of();
        if (trackInteractions && !verified.isEmpty()) {
            try {
                issued = interactions.issue(actorId, storeId, warehouseId,
                        verified.stream().map(CrossSellItem::productId).toList(), source);
            } catch (DataAccessException error) {
                log.warn("Recommendation identifiers unavailable: {}", error.getClass().getSimpleName());
            }
        }
        return new CrossSellResult(verified, source, tookMs, issued);
    }

    @Autowired
    void configureInteractions(AiInteractionDataAccess interactions,
            @Value("${sasms.features.ai-interactions.enabled:false}") boolean enabled) {
        this.interactions = interactions;
        this.trackInteractions = enabled;
    }

    /** Wired by Spring; tests that do not care about persistence keep the no-op recorder. */
    @Autowired(required = false)
    public void setRecommendationRecorder(AiRecommendationRecorder recorder) {
        this.recorder = recorder == null ? AiRecommendationRecorder.NOOP : recorder;
    }

    /**
     * D55 section 8.1: store (cart product -> suggested product) rows off the request thread. The queue is bounded
     * and failures are only logged, so the POS answer never waits for, or fails because of, this write.
     */
    private void recordAsync(
            Map<String, UUID> cartProducts, List<CrossSellItem> verified, String source, LlmAdapter adapter) {
        if (verified.isEmpty() || recorder == AiRecommendationRecorder.NOOP) {
            return;
        }
        String tableSource = switch (source) {
            case "AI" -> "LLM";
            case "CACHE" -> "CACHE";
            default -> "RULE";
        };
        String model = "RULE_FALLBACK".equals(source) ? "rules-" + RULES_VERSION : adapter.modelVersion();
        List<AiRecommendationRecorder.Row> rows = new ArrayList<>();
        for (UUID cartProduct : cartProducts.values()) {
            for (int rank = 0; rank < verified.size() && rows.size() < MAX_RECORDED_ROWS; rank++) {
                CrossSellItem item = verified.get(rank);
                if (!cartProduct.equals(item.productId())) {
                    // Rank score in (0,1]; it orders suggestions, it is not a model confidence.
                    rows.add(new AiRecommendationRecorder.Row(cartProduct, item.productId(), tableSource,
                            BigDecimal.valueOf(Math.max(0.1, 1.0 - 0.1 * rank)).setScale(4, RoundingMode.HALF_UP),
                            model));
                }
            }
        }
        try {
            recordExecutor.execute(() -> {
                try {
                    recorder.record(rows);
                } catch (RuntimeException e) {
                    log.warn("[AiCrossSellService] ai_recommendations write skipped: {}", e.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("[AiCrossSellService] ai_recommendations queue full, row batch dropped");
        }
    }

    private record LlmOutcome(List<CrossSellCandidate> candidates, String reason, boolean fromCache) {
        LlmOutcome(List<CrossSellCandidate> candidates, String reason) {
            this(candidates, reason, false);
        }
    }

    /** Runs once per key at a time: re-check the cache, ask the breaker, call the model, cache a usable answer. */
    private LlmOutcome lead(
            LlmAdapter adapter, String cacheKey, List<String> cartSkus, UUID storeId, UUID warehouseId) {
        List<CrossSellCandidate> again = cacheManager.get(cacheKey);
        if (again != null && !again.isEmpty()) {
            return new LlmOutcome(again, "NONE", true);
        }
        if (!circuitBreaker.allowRequest()) {
            log.warn("[AiCrossSellService] Circuit breaker {} -> Fast fallback to Rule Engine", circuitBreaker.state());
            return new LlmOutcome(null, "CIRCUIT_OPEN");
        }
        Callable<List<CrossSellCandidate>> call;
        if (adapter.usesCatalog()) {
            // A live model must choose among what this warehouse can sell; read it before starting the timed call.
            AiCrossSellDataAccess.CatalogContext context =
                    dataAccess.findCatalogContext(cartSkus, warehouseId, MAX_CATALOG_OPTIONS);
            List<LlmAdapter.CatalogItem> cart = context.cart().stream().map(AiCrossSellService::catalogItem).toList();
            List<LlmAdapter.CatalogItem> options =
                    context.options().stream().map(AiCrossSellService::catalogItem).toList();
            call = () -> adapter.generateCrossSell(cart, options, storeId.toString());
        } else {
            call = () -> adapter.generateCrossSell(cartSkus, storeId.toString());
        }
        LlmOutcome outcome = callLlm(adapter, call);
        if (outcome.candidates() != null && !outcome.candidates().isEmpty()) {
            cacheManager.put(cacheKey, outcome.candidates());
        }
        return outcome;
    }

    private LlmAdapter currentAdapter() {
        return "GEMINI".equalsIgnoreCase(activeProvider) ? geminiAdapter : openAiAdapter;
    }

    private static LlmAdapter.CatalogItem catalogItem(AiCrossSellDataAccess.CatalogEntry entry) {
        return new LlmAdapter.CatalogItem(entry.sku(), entry.name(), entry.categoryName());
    }

    private LlmOutcome callLlm(LlmAdapter adapter, Callable<List<CrossSellCandidate>> call) {
        Future<List<CrossSellCandidate>> future = null;
        try {
            future = llmExecutor.submit(call);
            List<CrossSellCandidate> result = future.get(TIMEOUT_LIMIT_MS, TimeUnit.MILLISECONDS);
            circuitBreaker.recordSuccess();
            if (result == null || result.isEmpty()) {
                return new LlmOutcome(null, "LLM_EMPTY_RESULT");
            }
            return new LlmOutcome(result, "NONE");
        } catch (TimeoutException e) {
            future.cancel(true);
            circuitBreaker.recordFailure();
            log.warn("[AiCrossSellService] Call to {} timed out after {}ms -> Fallback triggered (BR-09)",
                    adapter.getProviderName(), TIMEOUT_LIMIT_MS);
            return new LlmOutcome(null, "LLM_TIMEOUT_EXCEEDED_2500MS");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            circuitBreaker.recordFailure();
            return new LlmOutcome(null, "LLM_INTERRUPTED");
        } catch (ExecutionException e) {
            circuitBreaker.recordFailure();
            log.error("[AiCrossSellService] Error executing LLM adapter: {}", e.getCause() == null
                    ? e.getMessage() : e.getCause().getClass().getSimpleName());
            return new LlmOutcome(null, "LLM_ERROR");
        } catch (RejectedExecutionException e) {
            circuitBreaker.recordFailure();
            return new LlmOutcome(null, "LLM_BULKHEAD_FULL");
        }
    }

    private List<CrossSellItem> verify(
            List<CrossSellCandidate> candidates, List<String> cartSkus, UUID warehouseId, int limit) {
        Map<String, String> reasonBySku = new LinkedHashMap<>();
        for (CrossSellCandidate candidate : candidates) {
            if (!cartSkus.contains(candidate.sku())) {
                reasonBySku.putIfAbsent(candidate.sku(), candidate.reason());
            }
        }
        if (reasonBySku.isEmpty()) {
            return List.of();
        }
        Map<String, VerifiedProduct> bySku = new LinkedHashMap<>();
        for (VerifiedProduct product : dataAccess.findSellableProducts(reasonBySku.keySet(), warehouseId)) {
            bySku.put(product.sku(), product);
        }
        List<CrossSellItem> items = new ArrayList<>();
        for (Map.Entry<String, String> entry : reasonBySku.entrySet()) {
            VerifiedProduct product = bySku.get(entry.getKey());
            if (product == null) {
                continue;
            }
            items.add(new CrossSellItem(
                    product.productId(),
                    product.sku(),
                    product.name(),
                    product.listPrice(),
                    product.availableQuantity(),
                    isSerialized(product.categoryName()),
                    entry.getValue()));
            if (items.size() >= limit) {
                break;
            }
        }
        return items;
    }

    private List<CrossSellItem> verifyCatalogFallback(List<String> cartSkus, UUID warehouseId, int limit) {
        List<VerifiedProduct> fallbackProducts = dataAccess.findFallbackSellableProducts(cartSkus, warehouseId, limit);
        if (fallbackProducts == null || fallbackProducts.isEmpty()) {
            return List.of();
        }
        List<CrossSellItem> items = new ArrayList<>();
        for (VerifiedProduct product : fallbackProducts) {
            if (product == null || cartSkus.contains(product.sku())) {
                continue;
            }
            boolean serialized = isSerialized(product.categoryName());
            boolean compatibleAccessory = !serialized && isAccessoryCategory(product.categoryName());
            String matchType = compatibleAccessory ? "COMPATIBLE" : "IN_STOCK_ONLY";
            String reason = compatibleAccessory
                    ? "Phụ kiện tương thích còn tồn kho tại cửa hàng (Luật dự phòng SASMS)"
                    : "Sản phẩm khác còn tồn kho tại cửa hàng (không thuộc nhóm phụ kiện)";
            items.add(new CrossSellItem(
                    product.productId(),
                    product.sku(),
                    product.name(),
                    product.listPrice(),
                    product.availableQuantity(),
                    serialized,
                    reason,
                    matchType));
            if (items.size() >= limit) {
                break;
            }
        }
        return items;
    }

    static boolean isAccessoryCategory(String categoryName) {
        if (categoryName == null) {
            return false;
        }
        String lower = categoryName.toLowerCase(Locale.ROOT);
        return lower.contains("phụ kiện") || lower.contains("phu kien")
                || lower.contains("accessory") || lower.contains("cáp")
                || lower.contains("sạc") || lower.contains("giá treo")
                || lower.contains("tai nghe");
    }

    static boolean isSerialized(String categoryName) {
        if (categoryName == null) {
            return false;
        }
        String normalized = categoryName.strip().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        return SERIALIZED_CATEGORIES.contains(normalized);
    }

    private static Map<String, UUID> declaredProductIds(CrossSellRequest request) {
        Map<String, UUID> declared = new LinkedHashMap<>();
        if (request.items() == null) {
            return declared;
        }
        for (CartItemInput item : request.items()) {
            if (item == null || item.sku() == null || item.sku().isBlank()
                    || item.productId() == null || item.productId().isBlank()) {
                continue;
            }
            declared.put(item.sku().strip().toUpperCase(Locale.ROOT), parseUuid(item.productId(), "product_id"));
        }
        return declared;
    }

    private static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(field + " must be a UUID");
        }
    }

    /**
     * Provider used by POS cross-sell, from {@code sasms.ai.provider} (env {@code SASMS_AI_PROVIDER}).
     * Default GEMINI: only {@code SASMS_AI_GEMINI_API_KEY} has to be set. An unknown value stops startup.
     */
    @Autowired(required = false)
    public void configureProvider(@Value("${sasms.ai.provider:GEMINI}") String provider) {
        String value = provider == null ? "" : provider.strip();
        if (!"GEMINI".equalsIgnoreCase(value) && !"OPENAI".equalsIgnoreCase(value)) {
            throw new IllegalStateException("sasms.ai.provider must be OPENAI or GEMINI");
        }
        setActiveProvider(value);
        if (isGeminiWithoutKey()) {
            log.warn("[AiCrossSellService] AI provider is GEMINI but SASMS_AI_GEMINI_API_KEY is not set: "
                    + "POS cross-sell will use rule-based suggestions until the key is configured");
        }
    }

    /** True when Gemini is the active provider but cannot call the API (no key configured). */
    public boolean isGeminiWithoutKey() {
        return "GEMINI".equals(activeProvider) && geminiAdapter != null && geminiAdapter.isUnconfigured();
    }

    public void setActiveProvider(String provider) {
        if ("GEMINI".equalsIgnoreCase(provider) || "OPENAI".equalsIgnoreCase(provider)) {
            this.activeProvider = provider.toUpperCase(Locale.ROOT);
            log.info("[AiCrossSellService] Switched active provider to {}", this.activeProvider);
        }
    }

    public String getActiveProvider() {
        LlmAdapter adapter = currentAdapter();
        return adapter != null && adapter.isExternalProvider() ? adapter.getProviderName() : "RULE_FALLBACK";
    }

    public void setCircuitBreakerOpen(boolean open) {
        circuitBreaker.force(open);
        log.warn("[AiCrossSellService] Circuit breaker state forced to: {}", circuitBreaker.state());
    }

    public boolean isCircuitBreakerOpen() {
        return circuitBreaker.state() == AiCircuitBreaker.State.OPEN;
    }

    public AiCircuitBreaker.State circuitBreakerState() {
        return circuitBreaker.state();
    }

    /** Admin/diagnostic: raw adapter candidates, no price/stock, requires global ai.use. */
    public LlmAdapter.CallResult simulate(UUID actorId, String provider, List<String> skuIds) {
        if (!permissionChecker.hasPermission(actorId, AI_USE_PERMISSION, null)) {
            throw new AiScopeDeniedException("global ai.use is required");
        }
        LlmAdapter adapter = "GEMINI".equalsIgnoreCase(provider) ? geminiAdapter : openAiAdapter;
        if (adapter != null && !adapter.isExternalProvider()) {
            return adapter.generateCrossSell(skuIds, "simulate");
        }
        long start = System.currentTimeMillis();
        List<CrossSellCandidate> candidates = ruleFallbackEngine.generateFallbackCandidates(skuIds);
        return new LlmAdapter.CallResult(candidates, new LlmAdapter.LlmCallLog(
                "RULE_FALLBACK", "rules-" + RULES_VERSION, System.currentTimeMillis() - start, 0, 0, true, null));
    }

    /** Wired by Spring. Without it events are rejected rather than reported as RECORDED. */
    @Autowired(required = false)
    public void setEventRecorder(AiEventRecorder eventRecorder) {
        this.eventRecorder = eventRecorder;
    }

    /**
     * BUG-D73-01 / BR-10: persists POS telemetry (SHOWN / ACCEPTED), one row per suggested product.
     * Same gate as the suggestion call: ai.use for the store and a warehouse of that store. SKUs must exist.
     *
     * @return number of rows written
     */
    public int recordEvent(UUID actorId, AiEventRequest request) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (request == null || request.eventType() == null || request.eventType().isBlank()) {
            throw new IllegalArgumentException("event_type is required and cannot be blank");
        }
        String eventType = request.eventType().strip().toUpperCase(Locale.ROOT);
        if (!"SHOWN".equals(eventType) && !"ACCEPTED".equals(eventType)) {
            throw new IllegalArgumentException("event_type must be SHOWN or ACCEPTED");
        }
        if (request.storeId() == null || request.warehouseId() == null) {
            throw new IllegalArgumentException("store_id and warehouse_id are required");
        }
        String source = eventSource(request.source());
        List<String> skus = eventSkus(request);
        if ("ACCEPTED".equals(eventType) && skus.size() != 1) {
            throw new IllegalArgumentException("ACCEPTED must name exactly one sku_id");
        }

        if (!permissionChecker.hasPermission(actorId, AI_USE_PERMISSION, request.storeId())) {
            throw new AiScopeDeniedException("ai.use is not granted for the requested store");
        }
        if (!dataAccess.warehouseBelongsToStore(request.warehouseId(), request.storeId())) {
            throw new AiScopeDeniedException("warehouse does not belong to the requested store");
        }
        Map<String, UUID> products = dataAccess.findProductIdsBySku(skus);
        List<AiEventRecorder.Row> rows = new ArrayList<>();
        for (String sku : skus) {
            UUID productId = products.get(sku);
            if (productId == null) {
                throw new AiSkuNotFoundException("SKU not found: " + sku);
            }
            rows.add(new AiEventRecorder.Row(eventType, request.storeId(), request.warehouseId(), productId,
                    source, actorId));
        }

        AiEventRecorder target = eventRecorder;
        if (target == null) {
            throw new IllegalStateException("AI event store is not configured");
        }
        target.record(rows);
        log.info("[AI-EVENT] type={} store={} products={} source={}",
                eventType, request.storeId(), rows.size(), source);
        return rows.size();
    }

    /** Maps the source the POS received (AI / CACHE / RULE_FALLBACK) to the table vocabulary. */
    static String eventSource(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("source is required");
        }
        return switch (value.strip().toUpperCase(Locale.ROOT)) {
            case "AI", "LLM" -> "LLM";
            case "CACHE" -> "CACHE";
            case "RULE_FALLBACK", "RULE" -> "RULE";
            default -> throw new IllegalArgumentException("source must be AI, CACHE or RULE_FALLBACK");
        };
    }

    private static List<String> eventSkus(AiEventRequest request) {
        List<String> raw = new ArrayList<>();
        if (request.skuId() != null) {
            raw.add(request.skuId());
        }
        if (request.skuIds() != null) {
            raw.addAll(request.skuIds());
        }
        Set<String> unique = new java.util.LinkedHashSet<>();
        for (String sku : raw) {
            if (sku != null && !sku.isBlank()) {
                unique.add(sku.strip().toUpperCase(Locale.ROOT));
            }
        }
        if (unique.isEmpty()) {
            throw new IllegalArgumentException("sku_id or sku_ids is required");
        }
        if (unique.size() > CrossSellRequest.MAX_LIMIT) {
            throw new IllegalArgumentException("at most " + CrossSellRequest.MAX_LIMIT + " SKUs per event");
        }
        return List.copyOf(unique);
    }
}
