package com.smartelectronicsupermarket.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.LlmAdapter.LlmCallLog;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.controller.AiCrossSellController;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess;
import com.smartelectronicsupermarket.ai.dto.CrossSellRequest;
import com.smartelectronicsupermarket.ai.service.AiCacheManager;
import com.smartelectronicsupermarket.ai.service.AiCrossSellService;
import com.smartelectronicsupermarket.ai.service.AiRuleFallbackEngine;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.TrustedActorAuthenticationToken;
import org.junit.jupiter.api.Test;

class AiDiagnosticConcurrencyTest {
    @Test
    void metadataBelongsToTheRequestEvenWhenTheSecondRequestFinishesFirst() throws Exception {
        var waiting = new CountDownLatch(1);
        var secondDone = new CountDownLatch(1);
        var adapter = new OpenAiAdapter() {
            @Override public CallResult generateCrossSell(List<String> skus, String storeId) {
                var result = super.generateCrossSell(skus, storeId);
                var call = new LlmCallLog("MOCK", modelVersion(), skus.size(), 0, 0, true, null);
                if (Thread.currentThread().getName().equals("first-request")) {
                    waiting.countDown();
                    await(secondDone);
                }
                return new CallResult(result.candidates(), call);
            }
        };
        UUID actor = UUID.randomUUID();
        var permissions = mock(PermissionChecker.class);
        when(permissions.hasPermission(actor, "ai.use", null)).thenReturn(true);
        var service = new AiCrossSellService(adapter, new GeminiAdapter(), new AiRuleFallbackEngine(),
                new AiCacheManager(), permissions, mock(AiCrossSellDataAccess.class));
        var controller = new AiCrossSellController(service);
        var auth = new TrustedActorAuthenticationToken(new AuthenticatedActor(actor));
        var factory = Thread.ofPlatform().name("first-request").factory();
        try (var first = Executors.newSingleThreadExecutor(factory);
             var second = Executors.newSingleThreadExecutor()) {
            var firstReply = first.submit(() -> controller.simulateAdapterCall("OPENAI", request(List.of("TV-A")), auth));
            assertTrue(waiting.await(5, TimeUnit.SECONDS));
            var secondReply = second.submit(() -> {
                try {
                    return controller.simulateAdapterCall("OPENAI", request(List.of("PHONE-A", "PHONE-B")), auth);
                } finally {
                    secondDone.countDown();
                }
            });
            var a = firstReply.get(5, TimeUnit.SECONDS).getBody();
            var b = secondReply.get(5, TimeUnit.SECONDS).getBody();
            assertEquals(1, ((LlmCallLog) a.get("call_log")).durationMs());
            assertEquals(2, ((LlmCallLog) b.get("call_log")).durationMs());
            assertEquals("MOCK", ((LlmCallLog) a.get("call_log")).provider());
            assertEquals(0, ((LlmCallLog) b.get("call_log")).promptTokens());
            assertNotEquals(a.get("candidates"), b.get("candidates"));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private static CrossSellRequest request(List<String> skus) {
        return new CrossSellRequest(UUID.randomUUID().toString(), UUID.randomUUID().toString(), null, skus, 4);
    }
}
