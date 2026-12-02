package com.smartelectronicsupermarket.catalog.controller;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.catalog.dto.BrandListResponse;
import com.smartelectronicsupermarket.catalog.dto.BrandResponse;
import com.smartelectronicsupermarket.catalog.dto.CategoryListResponse;
import com.smartelectronicsupermarket.catalog.dto.CategoryResponse;
import com.smartelectronicsupermarket.catalog.service.CatalogMetadataService;
import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Exposes read-only brand and category lists for catalog filtering and SKU creation. */
@RestController
@RequestMapping("/api/v1")
public class CatalogMetadataController {

    private final CatalogMetadataService metadataService;

    public CatalogMetadataController(CatalogMetadataService metadataService) {
        this.metadataService = metadataService;
    }

    @GetMapping("/brands")
    public BrandListResponse listBrands(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            Authentication authentication) {
        List<BrandResponse> items = metadataService
                .listBrands(TrustedActorAccess.actorId(authentication), storeId)
                .stream()
                .map(brand -> new BrandResponse(brand.id(), brand.name()))
                .toList();
        return new BrandListResponse(items, items.size());
    }

    @GetMapping("/categories")
    public CategoryListResponse listCategories(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            Authentication authentication) {
        List<CategoryResponse> items = metadataService
                .listCategories(TrustedActorAccess.actorId(authentication), storeId)
                .stream()
                .map(category -> new CategoryResponse(category.id(), category.parentId(), category.name()))
                .toList();
        return new CategoryListResponse(items, items.size());
    }
}
