package com.smartelectronicsupermarket.storefront;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("postgresql & !local-demo")
@ConditionalOnProperty(name = "sasms.features.storefront.enabled", havingValue = "true")
class StorefrontService {
    // Only published, explicitly allowlisted fields from the free-form specification JSON.
    private static final String PRODUCTS = """
            SELECT p.sku,p.name,p.description,b.name AS brand,c.name AS category,p.list_price,p.warranty_months,
                   jsonb_strip_nulls(jsonb_build_object(
                    'screen_size', CASE WHEN jsonb_typeof(p.specifications->'screen_size') IN ('string','number') THEN p.specifications->'screen_size' END,
                    'resolution', CASE WHEN jsonb_typeof(p.specifications->'resolution')='string' THEN p.specifications->'resolution' END,
                    'power', CASE WHEN jsonb_typeof(p.specifications->'power') IN ('string','number') THEN p.specifications->'power' END
                   )) AS public_specs,
                   EXISTS(SELECT 1 FROM sasms.stock_availability a
                     WHERE a.product_id=p.id AND a.warehouse_id=? AND a.available>0) AS available
            FROM sasms.products p JOIN sasms.brands b ON b.id=p.brand_id
            JOIN sasms.categories c ON c.id=p.category_id
            WHERE p.is_active AND p.list_price>0 AND EXISTS (
              SELECT 1 FROM sasms.warehouses w JOIN sasms.stores s ON s.id=w.store_id
              WHERE w.id=? AND s.id=? AND s.is_active
            )
            """;
    private static final String ORDERS = """
            SELECT o.id,o.code,o.status,o.total_amount,o.hold_expires_at,o.created_at,
                   COALESCE(p.status,'UNPAID') AS payment_status,
                   COALESCE(d.status,'NOT_SCHEDULED') AS delivery_status
            FROM storefront.checkouts c JOIN sasms.sales_orders o ON o.id=c.order_id AND o.customer_id=c.customer_id
            LEFT JOIN LATERAL (SELECT status FROM sasms.payments p WHERE p.order_id=o.id
              ORDER BY (p.status='CAPTURED') DESC,p.created_at DESC,p.id DESC LIMIT 1) p ON TRUE
            LEFT JOIN LATERAL (SELECT status FROM sasms.deliveries d WHERE d.order_id=o.id
              ORDER BY d.scheduled_at DESC NULLS LAST,d.id DESC LIMIT 1) d ON TRUE
            WHERE c.customer_id=?
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final UUID store;
    private final UUID warehouse;

    StorefrontService(JdbcTemplate jdbc, ObjectMapper json,
            @Value("${sasms.storefront.store-id}") UUID store,
            @Value("${sasms.storefront.warehouse-id}") UUID warehouse) {
        this.jdbc = jdbc;
        this.json = json;
        this.store = store;
        this.warehouse = warehouse;
    }

    List<Product> catalog(String search, String sku, int offset) {
        if (search.length() > 80 || offset < 0 || offset > 10_000) throw new IllegalArgumentException("Invalid search");
        String pattern = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query(PRODUCTS + """
                AND (CAST(? AS text) IS NULL OR p.sku=?)
                AND (p.name ILIKE ? OR p.sku ILIKE ?) ORDER BY p.sku LIMIT 24 OFFSET ?
                """, (rs, n) -> new Product(rs.getString("sku"), rs.getString("name"), rs.getString("description"),
                    rs.getString("brand"), rs.getString("category"), rs.getBigDecimal("list_price"),
                    rs.getInt("warranty_months"), json.readTree(rs.getString("public_specs")), rs.getBoolean("available")),
                warehouse, warehouse, store, sku, sku, pattern, pattern, offset);
    }

    Product product(String sku) {
        return catalog("", sku, 0).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product was not found"));
    }

    void limit(String scope, String subject, int quota) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT storefront.rate(?,?,?)", Boolean.class, scope, subject, quota))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
    }

    @Transactional
    OrderDetail checkout(UUID customer, Checkout request, UUID key) {
        if (request.items() == null || request.items().isEmpty() || request.items().size() > 4) {
            throw new IllegalArgumentException("Invalid cart");
        }
        var sorted = new TreeMap<String, Integer>();
        for (Item item : request.items()) {
            if (item == null || item.sku() == null || item.sku().length() > 64 || item.quantity() < 1 || item.quantity() > 4
                    || sorted.putIfAbsent(item.sku().strip().toUpperCase(Locale.ROOT), item.quantity()) != null) {
                throw new IllegalArgumentException("Invalid cart line");
            }
        }
        var items = sorted.entrySet().stream().map(item -> new Item(item.getKey(),item.getValue())).toList();
        String recipient = requireLength(request.recipient(), 1, 100);
        String address = requireLength(request.address(), 5, 240);
        String phone = requireLength(request.phone(), 8, 16);
        if (!phone.matches("[+]?[0-9]{8,15}")) throw new IllegalArgumentException("Invalid contact phone");
        String payload = json.writeValueAsString(List.of(store,warehouse,recipient,phone,address,items));
        UUID id = jdbc.queryForObject("SELECT storefront.create_hold(?,?,?,?,?,?,?,?,?::jsonb)",
                UUID.class, customer, store, warehouse, key, digest(payload), recipient, phone, address,
                json.writeValueAsString(items));
        return detail(customer,id);
    }

    List<Order> orders(UUID customer, int offset) {
        if (offset < 0 || offset > 10_000) throw new IllegalArgumentException("Invalid offset");
        return jdbc.query(ORDERS + " ORDER BY o.created_at DESC,o.id DESC LIMIT 24 OFFSET ?", StorefrontService::order, customer, offset);
    }

    @Transactional(readOnly = true)
    OrderDetail detail(UUID customer, UUID id) {
        Order header = jdbc.query(ORDERS + " AND o.id=?", StorefrontService::order, customer, id)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        List<Line> lines = jdbc.query("""
                SELECT p.sku,p.name,i.quantity,i.unit_price FROM storefront.checkouts c
                JOIN sasms.sales_orders o ON o.id=c.order_id AND o.customer_id=c.customer_id
                JOIN sasms.sales_order_items i ON i.order_id=o.id JOIN sasms.products p ON p.id=i.product_id
                WHERE c.customer_id=? AND o.id=? ORDER BY p.sku
                """, (rs,n) -> new Line(rs.getString("sku"),rs.getString("name"),rs.getInt("quantity"),rs.getBigDecimal("unit_price")),
                customer,id);
        return new OrderDetail(header, lines);
    }

    void cancel(UUID customer, UUID order) {
        jdbc.queryForList("SELECT storefront.cancel_order(?,?)", customer, order);
    }

    Name profile(UUID customer) {
        return new Name(jdbc.queryForObject("SELECT full_name FROM sasms.customers WHERE id=?", String.class,customer));
    }

    static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String requireLength(String raw, int min, int max) {
        String value = Objects.requireNonNullElse(raw, "").strip();
        if (value.length() < min || value.length() > max || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid delivery information");
        }
        return value;
    }

    private static Order order(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Order(rs.getObject("id",UUID.class),rs.getString("code"),rs.getString("status"),rs.getBigDecimal("total_amount"),
                rs.getObject("hold_expires_at",OffsetDateTime.class),rs.getObject("created_at",OffsetDateTime.class),
                rs.getString("payment_status"),rs.getString("delivery_status"));
    }

    record Product(String sku,String name,String description,String brand,String category,BigDecimal price,
                   int warrantyMonths,JsonNode specifications,boolean available) {}
    record Item(String sku,int quantity) {}
    record Checkout(String recipient,String phone,String address,List<Item> items) {}
    record Name(String displayName) {}
    record Order(UUID id,String code,String status,BigDecimal total,OffsetDateTime expiresAt,OffsetDateTime createdAt,
                 String paymentStatus,String deliveryStatus) {}
    record Line(String sku,String name,int quantity,BigDecimal unitPrice) {}
    record OrderDetail(Order order,List<Line> lines) {}
}
