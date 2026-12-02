package com.smartelectronicsupermarket.catalog.data;

import java.util.List;

public interface CatalogMetadataDataAccess {

    List<BrandRecord> listBrands();

    List<CategoryRecord> listCategories();
}
