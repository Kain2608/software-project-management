package com.smartelectronicsupermarket.catalog.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.catalog.data.BrandRecord;
import com.smartelectronicsupermarket.catalog.data.CategoryRecord;
import com.smartelectronicsupermarket.catalog.service.CatalogMetadataService;
import com.smartelectronicsupermarket.common.web.ApiExceptionHandler;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.TrustedActorAuthenticationToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CatalogMetadataControllerTest {

    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000902");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID BRAND_ID = UUID.fromString("00000000-0000-4000-8000-000000000020");
    private static final UUID CATEGORY_ID = UUID.fromString("00000000-0000-4000-8000-000000000021");

    private CatalogMetadataService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(CatalogMetadataService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CatalogMetadataController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void listsBrandsAndCategoriesAcrossGlobalAndStoreScopes() throws Exception {
        when(service.listBrands(ACTOR_ID, null)).thenReturn(List.of(new BrandRecord(BRAND_ID, "Hãng DEMO")));
        when(service.listCategories(ACTOR_ID, STORE_ID))
                .thenReturn(List.of(new CategoryRecord(CATEGORY_ID, null, "Tivi DEMO")));

        mockMvc.perform(get("/api/v1/brands").principal(trustedActor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].brand_id").value(BRAND_ID.toString()))
                .andExpect(jsonPath("$.items[0].name").value("Hãng DEMO"));

        mockMvc.perform(get("/api/v1/categories")
                        .principal(trustedActor())
                        .queryParam("store_id", STORE_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].category_id").value(CATEGORY_ID.toString()))
                .andExpect(jsonPath("$.items[0].parent_id").doesNotExist())
                .andExpect(jsonPath("$.items[0].name").value("Tivi DEMO"));
    }

    @Test
    void forbiddenErrorsDoNotLeakInternalPermissionMessages() throws Exception {
        when(service.listBrands(ACTOR_ID, null)).thenThrow(new AccessDeniedException("secret catalog.read SQL info"));
        when(service.listCategories(ACTOR_ID, STORE_ID)).thenThrow(new AccessDeniedException("secret store SQL info"));

        mockMvc.perform(get("/api/v1/brands").principal(trustedActor()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(content().string(not(containsString("secret"))));

        mockMvc.perform(get("/api/v1/categories")
                        .principal(trustedActor())
                        .queryParam("store_id", STORE_ID.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(content().string(not(containsString("secret"))));
    }

    private static TrustedActorAuthenticationToken trustedActor() {
        return new TrustedActorAuthenticationToken(new AuthenticatedActor(ACTOR_ID));
    }
}
