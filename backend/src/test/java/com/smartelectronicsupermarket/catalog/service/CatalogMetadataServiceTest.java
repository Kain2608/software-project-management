package com.smartelectronicsupermarket.catalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.catalog.data.BrandRecord;
import com.smartelectronicsupermarket.catalog.data.CatalogMetadataDataAccess;
import com.smartelectronicsupermarket.catalog.data.CategoryRecord;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class CatalogMetadataServiceTest {

    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000902");
    private static final UUID STORE_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");

    private CatalogMetadataDataAccess dataAccess;
    private PermissionChecker permissionChecker;
    private CatalogMetadataService service;

    @BeforeEach
    void setUp() {
        dataAccess = mock(CatalogMetadataDataAccess.class);
        permissionChecker = mock(PermissionChecker.class);
        service = new CatalogMetadataService(dataAccess, permissionChecker);
    }

    @Test
    void enforcesCatalogReadAcrossGlobalAndStoreScopes() {
        when(permissionChecker.hasPermission(ACTOR_ID, "catalog.read", null)).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> service.listBrands(ACTOR_ID, null));
        assertThrows(AccessDeniedException.class, () -> service.listCategories(ACTOR_ID, null));
        verifyNoInteractions(dataAccess);

        BrandRecord brand = new BrandRecord(UUID.randomUUID(), "Hãng DEMO");
        CategoryRecord category = new CategoryRecord(UUID.randomUUID(), null, "Tivi DEMO");
        when(permissionChecker.hasPermission(ACTOR_ID, "catalog.read", STORE_ID)).thenReturn(true);
        when(dataAccess.listBrands()).thenReturn(List.of(brand));
        when(dataAccess.listCategories()).thenReturn(List.of(category));

        assertEquals(List.of(brand), service.listBrands(ACTOR_ID, STORE_ID));
        assertEquals(List.of(category), service.listCategories(ACTOR_ID, STORE_ID));
        verify(permissionChecker, times(2)).hasPermission(ACTOR_ID, "catalog.read", STORE_ID);
    }

    @Test
    void rejectsNullActorBeforePermissionLookup() {
        assertThrows(IllegalArgumentException.class, () -> service.listBrands(null, STORE_ID));
        assertThrows(IllegalArgumentException.class, () -> service.listCategories(null, null));
        verifyNoInteractions(permissionChecker, dataAccess);
    }
}
