package com.smartelectronicsupermarket.ai;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.controller.AiCrossSellController;
import com.smartelectronicsupermarket.ai.controller.AiExceptionHandler;
import com.smartelectronicsupermarket.ai.data.AiCrossSellDataAccess;
import com.smartelectronicsupermarket.ai.data.AiEventRecorder;
import com.smartelectronicsupermarket.ai.dto.AiEventRequest;
import com.smartelectronicsupermarket.ai.service.AiCacheManager;
import com.smartelectronicsupermarket.ai.service.AiCrossSellService;
import com.smartelectronicsupermarket.ai.service.AiRuleFallbackEngine;
import com.smartelectronicsupermarket.common.web.ApiExceptionHandler;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.TrustedActorAuthenticationToken;

/** BUG-D73-01: SHOWN / ACCEPTED must reach the event store, behind the same scope gate as suggestions. */
class AiEventRecordingTest {

    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000811");
    private static final UUID STORE = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID OTHER_STORE = UUID.fromString("00000000-0000-0000-0000-000000000102");
    private static final UUID WAREHOUSE = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final UUID CASE_ID = UUID.fromString("00000000-0000-0000-0000-000000000901");
    private static final UUID CHARGER_ID = UUID.fromString("00000000-0000-0000-0000-000000000902");

    private PermissionChecker permissions;
    private AiCrossSellDataAccess dataAccess;
    private AiEventRecorder recorder;
    private AiCrossSellService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        permissions = mock(PermissionChecker.class);
        dataAccess = mock(AiCrossSellDataAccess.class);
        recorder = mock(AiEventRecorder.class);
        service = new AiCrossSellService(new OpenAiAdapter(), new GeminiAdapter(), new AiRuleFallbackEngine(),
                new AiCacheManager(), permissions, dataAccess);
        service.setEventRecorder(recorder);
        when(permissions.hasPermission(ACTOR, "ai.use", STORE)).thenReturn(true);
        when(dataAccess.warehouseBelongsToStore(WAREHOUSE, STORE)).thenReturn(true);
        when(dataAccess.findProductIdsBySku(anyCollection()))
                .thenReturn(Map.of("ACC-CASE-IP16", CASE_ID, "ACC-CHG-20W", CHARGER_ID));
        mockMvc = MockMvcBuilders.standaloneSetup(new AiCrossSellController(service))
                .setControllerAdvice(new AiExceptionHandler(), new ApiExceptionHandler())
                .build();
    }

    private ResultActions postEvent(String json) throws Exception {
        return mockMvc.perform(post("/api/v1/ai/events")
                .with(request -> {
                    request.setUserPrincipal(new TrustedActorAuthenticationToken(new AuthenticatedActor(ACTOR)));
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String event(String type, String skus, UUID store, String source) {
        return """
                {"event_type":"%s",%s,"store_id":"%s","warehouse_id":"%s","source":"%s"}
                """.formatted(type, skus, store, WAREHOUSE, source);
    }

    @SuppressWarnings("unchecked")
    private List<AiEventRecorder.Row> recordedRows() {
        ArgumentCaptor<List<AiEventRecorder.Row>> captor = ArgumentCaptor.forClass(List.class);
        verify(recorder).record(captor.capture());
        return captor.getValue();
    }

    @Test
    void shownPersistsOneRowPerDisplayedProduct() throws Exception {
        postEvent(event("SHOWN", "\"sku_ids\":[\"acc-case-ip16\",\"ACC-CHG-20W\",\"ACC-CASE-IP16\"]", STORE, "AI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("RECORDED")))
                .andExpect(jsonPath("$.recorded", is(2)));

        List<AiEventRecorder.Row> rows = recordedRows();
        assertEquals(List.of(
                new AiEventRecorder.Row("SHOWN", STORE, WAREHOUSE, CASE_ID, "LLM", ACTOR),
                new AiEventRecorder.Row("SHOWN", STORE, WAREHOUSE, CHARGER_ID, "LLM", ACTOR)), rows);
    }

    @Test
    void acceptedPersistsOneRowAndMapsTheSourceTheCashierSaw() throws Exception {
        postEvent(event("ACCEPTED", "\"sku_id\":\"ACC-CHG-20W\"", STORE, "RULE_FALLBACK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recorded", is(1)));

        assertEquals(List.of(new AiEventRecorder.Row("ACCEPTED", STORE, WAREHOUSE, CHARGER_ID, "RULE", ACTOR)),
                recordedRows());
    }

    @Test
    void storeWithoutAiUseIsForbiddenAndNothingIsWritten() throws Exception {
        postEvent(event("SHOWN", "\"sku_ids\":[\"ACC-CASE-IP16\"]", OTHER_STORE, "AI"))
                .andExpect(status().isForbidden());
        verify(recorder, never()).record(anyList());
    }

    @Test
    void warehouseOfAnotherStoreIsForbiddenAndNothingIsWritten() throws Exception {
        when(dataAccess.warehouseBelongsToStore(WAREHOUSE, STORE)).thenReturn(false);
        postEvent(event("ACCEPTED", "\"sku_id\":\"ACC-CASE-IP16\"", STORE, "AI"))
                .andExpect(status().isForbidden());
        verify(recorder, never()).record(anyList());
    }

    @Test
    void unknownSkuIsRejectedAndNoPartialBatchIsWritten() throws Exception {
        postEvent(event("SHOWN", "\"sku_ids\":[\"ACC-CASE-IP16\",\"FAKE-SKU\"]", STORE, "AI"))
                .andExpect(status().isUnprocessableContent());
        verify(recorder, never()).record(anyList());
    }

    @Test
    void acceptedWithSeveralSkusOrUnknownSourceIsABadRequest() throws Exception {
        postEvent(event("ACCEPTED", "\"sku_ids\":[\"ACC-CASE-IP16\",\"ACC-CHG-20W\"]", STORE, "AI"))
                .andExpect(status().isBadRequest());
        postEvent(event("SHOWN", "\"sku_ids\":[\"ACC-CASE-IP16\"]", STORE, "GUESS"))
                .andExpect(status().isBadRequest());
        verify(recorder, never()).record(anyList());
        verify(permissions, never()).hasPermission(any(), any(), any());
    }

    @Test
    void databaseFailureIsNeverReportedAsRecorded() throws Exception {
        doThrow(new DataAccessResourceFailureException("db down")).when(recorder).record(anyList());
        postEvent(event("SHOWN", "\"sku_ids\":[\"ACC-CASE-IP16\"]", STORE, "AI"))
                .andExpect(result -> {
                    if (result.getResponse().getStatus() == 200) {
                        throw new AssertionError("a failed write must not answer 200 RECORDED");
                    }
                });
    }

    @Test
    void missingEventStoreFailsClosed() {
        AiCrossSellService unwired = new AiCrossSellService(new OpenAiAdapter(), new GeminiAdapter(),
                new AiRuleFallbackEngine(), new AiCacheManager(), permissions, dataAccess);
        AiEventRequest request = new AiEventRequest("SHOWN", List.of("ACC-CASE-IP16"), null, STORE, WAREHOUSE, "AI");
        assertThrows(IllegalStateException.class, () -> unwired.recordEvent(ACTOR, request));
    }
}
