package com.smartelectronicsupermarket.catalog.data;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only access to brand and category master tables under sasms. */
@Repository
public class JdbcCatalogMetadataDataAccess implements CatalogMetadataDataAccess {

    static final String LIST_BRANDS_SQL = """
            SELECT b.id, b.name
            FROM sasms.brands b
            ORDER BY b.name ASC, b.id ASC
            """;

    static final String LIST_CATEGORIES_SQL = """
            SELECT c.id, c.parent_id, c.name
            FROM sasms.categories c
            ORDER BY c.name ASC, c.id ASC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcCatalogMetadataDataAccess(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<BrandRecord> listBrands() {
        return jdbcTemplate.query(
                LIST_BRANDS_SQL,
                (rs, rowNum) -> new BrandRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name")));
    }

    @Override
    public List<CategoryRecord> listCategories() {
        return jdbcTemplate.query(
                LIST_CATEGORIES_SQL,
                (rs, rowNum) -> new CategoryRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("parent_id", UUID.class),
                        rs.getString("name")));
    }
}
