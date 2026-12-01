package com.smartelectronicsupermarket.catalog.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcCatalogMetadataDataAccessTest {

    @Test
    void queriesSelectBrandsAndCategoriesReadOnlyInDeterministicOrder() {
        String brandsSql = JdbcCatalogMetadataDataAccess.LIST_BRANDS_SQL.replaceAll("\\s+", " ").toLowerCase();
        String categoriesSql = JdbcCatalogMetadataDataAccess.LIST_CATEGORIES_SQL.replaceAll("\\s+", " ").toLowerCase();

        assertTrue(brandsSql.contains("from sasms.brands"));
        assertTrue(brandsSql.contains("order by b.name asc, b.id asc"));
        assertFalse(brandsSql.contains("insert"));

        assertTrue(categoriesSql.contains("from sasms.categories"));
        assertTrue(categoriesSql.contains("c.parent_id"));
        assertTrue(categoriesSql.contains("order by c.name asc, c.id asc"));
        assertFalse(categoriesSql.contains("insert"));
    }

    @Test
    void mapsBrandAndCategoryLists() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        JdbcCatalogMetadataDataAccess dataAccess = new JdbcCatalogMetadataDataAccess(jdbcTemplate);
        UUID brandId = UUID.fromString("00000000-0000-4000-8000-000000000020");
        UUID catId = UUID.fromString("00000000-0000-4000-8000-000000000021");

        when(jdbcTemplate.query(eq(JdbcCatalogMetadataDataAccess.LIST_BRANDS_SQL), any(RowMapper.class)))
                .thenReturn(List.of(new BrandRecord(brandId, "Hãng DEMO")));
        when(jdbcTemplate.query(eq(JdbcCatalogMetadataDataAccess.LIST_CATEGORIES_SQL), any(RowMapper.class)))
                .thenReturn(List.of(new CategoryRecord(catId, null, "Tivi DEMO")));

        assertEquals(List.of(new BrandRecord(brandId, "Hãng DEMO")), dataAccess.listBrands());
        assertEquals(List.of(new CategoryRecord(catId, null, "Tivi DEMO")), dataAccess.listCategories());
    }
}
