package com.smartelectronicsupermarket.inventory.receipt.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ApiExceptionHandler;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptItemRecord;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptRecord;
import com.smartelectronicsupermarket.inventory.receipt.service.GoodsReceiptService;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.TrustedActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class GoodsReceiptControllerTest {

    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000901");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID WAREHOUSE_ID = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID RECEIPT_ID = UUID.fromString("00000000-0000-4000-8000-000000000060");
    private static final UUID RECEIPT_ITEM_ID = UUID.fromString("00000000-0000-4000-8000-000000000061");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-4000-8000-000000000030");

    private GoodsReceiptService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(GoodsReceiptService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new GoodsReceiptController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void returnsReceiptsWithExpectedReceivedAndRemainingCounts() throws Exception {
        GoodsReceiptItemRecord item = new GoodsReceiptItemRecord(
                RECEIPT_ITEM_ID, RECEIPT_ID, PRODUCT_ID, "DEMO-TV-55", "Tivi DEMO 55 inch", 10, 3, 7);
        GoodsReceiptRecord receipt = new GoodsReceiptRecord(
                RECEIPT_ID, "DEMO-GR-001", "OPEN", WAREHOUSE_ID, "DEMO-HN-KHO", "Kho DEMO",
                STORE_ID, "DEMO-PO-001", "Nhà cung cấp mô phỏng",
                OffsetDateTime.parse("2026-11-22T09:47:41Z"), List.of(item));
        when(service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 50, 0)).thenReturn(List.of(receipt));

        mockMvc.perform(get("/api/v1/inventory/receipts")
                        .principal(trustedActor())
                        .queryParam("warehouse_id", WAREHOUSE_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].receipt_id").value(RECEIPT_ID.toString()))
                .andExpect(jsonPath("$.items[0].code").value("DEMO-GR-001"))
                .andExpect(jsonPath("$.items[0].warehouse_code").value("DEMO-HN-KHO"))
                .andExpect(jsonPath("$.items[0].warehouse_name").value("Kho DEMO"))
                .andExpect(jsonPath("$.items[0].items[0].receipt_item_id").value(RECEIPT_ITEM_ID.toString()))
                .andExpect(jsonPath("$.items[0].items[0].expected_qty").value(10))
                .andExpect(jsonPath("$.items[0].items[0].received_qty").value(3))
                .andExpect(jsonPath("$.items[0].items[0].remaining_qty").value(7));
    }

    @Test
    void returnsSafeForbiddenWithoutInternalDetails() throws Exception {
        when(service.listReceipts(ACTOR_ID, WAREHOUSE_ID, "OPEN", 50, 0))
                .thenThrow(new AccessDeniedException("internal inventory.receive secret SQL"));

        mockMvc.perform(get("/api/v1/inventory/receipts")
                        .principal(trustedActor())
                        .queryParam("warehouse_id", WAREHOUSE_ID.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(content().string(not(containsString("secret"))));
    }

    private static TrustedActorAuthenticationToken trustedActor() {
        return new TrustedActorAuthenticationToken(new AuthenticatedActor(ACTOR_ID));
    }
}
