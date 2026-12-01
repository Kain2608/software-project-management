package com.smartelectronicsupermarket.catalog.service;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.catalog.data.BrandRecord;
import com.smartelectronicsupermarket.catalog.data.CatalogMetadataDataAccess;
import com.smartelectronicsupermarket.catalog.data.CategoryRecord;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** Enforces V005 catalog.read permission before returning catalog brands and categories. */
@Service
public class CatalogMetadataService {

    private final CatalogMetadataDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public CatalogMetadataService(
            CatalogMetadataDataAccess dataAccess,
            PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    public List<BrandRecord> listBrands(UUID actorId, UUID storeId) {
        requireCatalogRead(actorId, storeId);
        return dataAccess.listBrands();
    }

    public List<CategoryRecord> listCategories(UUID actorId, UUID storeId) {
        requireCatalogRead(actorId, storeId);
        return dataAccess.listCategories();
    }

    private void requireCatalogRead(UUID actorId, UUID storeId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (!permissionChecker.hasPermission(actorId, "catalog.read", storeId)) {
            throw new AccessDeniedException(
                    "Required catalog read permission is missing for the requested scope");
        }
    }
}
