package com.smartelectronicsupermarket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Isolated PostgreSQL 16 integration test for Phase 4.2 Catalog (BUG-CAT-01 / BUG-CAT-02),
 * Warehouse Batch Receiving (BUG-UX-03), and live V005 RBAC isolation.
 * Requires explicit opt-in via SASMS_P42_PG_IT_ENABLED=true against an isolated non-5432 non-demo DB.
 */
@SpringBootTest
@Import(IsolatedPostgres.RuntimeConfiguration.class)
@ActiveProfiles("postgresql")
@EnabledIfEnvironmentVariable(named = "SASMS_P42_PG_IT_ENABLED", matches = "(?i)true")
class Phase42CatalogWarehousePgIntegrationTest {

    private static final String ENABLE_ENV = "SASMS_P42_PG_IT_ENABLED";
    private static final String ISSUER = "https://idp.sasms.p42.test";
    private static final String AUDIENCE = "sasms-api";

    private static final UUID STORE_A = UUID.fromString("42000000-0000-4000-8000-000000000101");
    private static final UUID STORE_B = UUID.fromString("42000000-0000-4000-8000-000000000102");
    private static final UUID WH_A = UUID.fromString("42000000-0000-4000-8000-000000000201");
    private static final UUID WH_B = UUID.fromString("42000000-0000-4000-8000-000000000202");

    private static final UUID BRAND_ID = UUID.fromString("42000000-0000-4000-8000-000000000301");
    private static final UUID CATEGORY_ID = UUID.fromString("42000000-0000-4000-8000-000000000302");
    private static final UUID SUPPLIER_ID = UUID.fromString("42000000-0000-4000-8000-000000000401");
    private static final UUID PO_ID = UUID.fromString("42000000-0000-4000-8000-000000000501");
    private static final UUID PO_ITEM_A = UUID.fromString("42000000-0000-4000-8000-000000000502");
    private static final UUID PO_ITEM_B = UUID.fromString("42000000-0000-4000-8000-000000000503");
    private static final UUID GR_ID = UUID.fromString("42000000-0000-4000-8000-000000000601");
    private static final UUID GR_ITEM_A = UUID.fromString("42000000-0000-4000-8000-000000000602");
    private static final UUID GR_ITEM_B = UUID.fromString("42000000-0000-4000-8000-000000000603");
    private static final UUID EXISTING_PRODUCT_ID = UUID.fromString("42000000-0000-4000-8000-000000000701");

    private static final UUID ACTOR_CATALOG = UUID.fromString("42000000-0000-4000-8000-000000000001");
    private static final UUID ACTOR_WAREHOUSE_A = UUID.fromString("42000000-0000-4000-8000-000000000002");
    private static final UUID ACTOR_CASHIER_A = UUID.fromString("42000000-0000-4000-8000-000000000003");
    private static final UUID ACTOR_MANAGER_A = UUID.fromString("42000000-0000-4000-8000-000000000004");

    private static final String SUB_CATALOG = "urn:sasms:p42-it:catalog";
    private static final String SUB_WAREHOUSE_A = "urn:sasms:p42-it:warehouse-a";
    private static final String SUB_CASHIER_A = "urn:sasms:p42-it:cashier-a";
    private static final String SUB_MANAGER_A = "urn:sasms:p42-it:manager-a";

    static {
        System.setProperty("user.timezone", "UTC");
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    private static HttpServer jwksServer;
    private static String jwksUri;
    private static JwtEncoder jwtEncoder;

    @Autowired
    private WebApplicationContext applicationContext;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        IsolatedPostgres.register(registry, IsolatedPostgres.Target.PHASE42);
        ensureJwksStarted();
        registry.add("sasms.jwt.issuer", () -> ISSUER);
        registry.add("sasms.jwt.audience", () -> AUDIENCE);
        registry.add("sasms.jwt.jwks-uri", () -> jwksUri);
        registry.add("sasms.features.pos-order-api.enabled", () -> "true");
        registry.add("sasms.features.pos-cash-payment-api.enabled", () -> "true");
    }

    private static synchronized void ensureJwksStarted() {
        if (jwksServer != null) return;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair kp = generator.generateKeyPair();
            RSAKey jwk = new RSAKey.Builder((RSAPublicKey) kp.getPublic())
                    .privateKey((RSAPrivateKey) kp.getPrivate())
                    .keyID("p42-it-key")
                    .build();
            String jwksJson = new JWKSet(jwk.toPublicJWK()).toString();
            jwtEncoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
            jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            jwksServer.createContext("/.well-known/jwks.json", ex -> {
                byte[] bytes = jwksJson.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                ex.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(bytes);
                }
            });
            jwksServer.start();
            jwksUri = "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/.well-known/jwks.json";
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @BeforeAll
    static void seedIsolatedPgFixtures() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv(ENABLE_ENV)));

        try (Connection conn = IsolatedPostgres.configured(IsolatedPostgres.Target.PHASE42).adminConnection()) {
            conn.setAutoCommit(false);
            try {
                cleanup(conn);
                seed(conn);
                conn.commit();
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    @AfterAll
    static void cleanupAndStopJwks() throws Exception {
        try {
            if ("true".equalsIgnoreCase(System.getenv(ENABLE_ENV))) {
                try (Connection conn = IsolatedPostgres.configured(IsolatedPostgres.Target.PHASE42).adminConnection()) {
                    conn.setAutoCommit(false);
                    try {
                        cleanup(conn);
                        conn.commit();
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    }
                }
            }
        } finally {
            if (jwksServer != null) {
                jwksServer.stop(0);
                jwksServer = null;
            }
        }
    }

    @BeforeEach
    void initMvc() {
        assumeTrue("true".equalsIgnoreCase(System.getenv(ENABLE_ENV)));
        mockMvc = MockMvcBuilders.webAppContextSetup(applicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void catalogActiveStatePersistenceAndV005RbacVerifiedOnRealPostgreSql16() throws Exception {
        String catalogJwt = tokenFor(SUB_CATALOG);
        String whJwt = tokenFor(SUB_WAREHOUSE_A);
        String cashierJwt = tokenFor(SUB_CASHIER_A);
        String managerJwt = tokenFor(SUB_MANAGER_A);

        // 1. Create product -> active=true, revision=0, DB default requires_installation=true (BUG-CAT-02 evidence)
        String createResp = mockMvc.perform(post("/api/v1/products")
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"P42-HDMI-3M","brand_id":"%s","category_id":"%s","name":"Cáp HDMI P42",
                                 "specifications":{"length_m":3,"resolution":"4K"},"price":250000,"warranty_months":12}
                                """.formatted(BRAND_ID, CATEGORY_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString();
        UUID createdId = UUID.fromString(objectMapper.readTree(createResp).get("product_id").asString());
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM sasms.products WHERE id = ?", Boolean.class, createdId));
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT requires_installation FROM sasms.products WHERE id = ?", Boolean.class, createdId));

        // 2. Price-only update preserves active=true -> revision 1
        mockMvc.perform(put("/api/v1/products/{id}", createdId)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_revision":0,"name":"Cáp HDMI P42","specifications":{"length_m":3,"resolution":"4K"},
                                 "price":270000,"warranty_months":12,"active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.active").value(true));
        assertEquals(Boolean.TRUE, jdbcTemplate.queryForObject(
                "SELECT is_active FROM sasms.products WHERE id = ?", Boolean.class, createdId));

        // 3. Deliberate deactivate (PUT active=false) + inactive update stays false + reactivate + stale revision 409
        mockMvc.perform(put("/api/v1/products/{id}", createdId)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_revision":1,"name":"Cáp HDMI P42","specifications":{"length_m":3,"resolution":"4K"},
                                 "price":270000,"warranty_months":12,"active":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(put("/api/v1/products/{id}", createdId)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_revision":2,"name":"Cáp HDMI P42 Ngừng bán","specifications":{"length_m":3,"resolution":"4K"},
                                 "price":270000,"warranty_months":12,"active":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(put("/api/v1/products/{id}", createdId)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_revision":3,"name":"Cáp HDMI P42","specifications":{"length_m":3,"resolution":"4K"},
                                 "price":270000,"warranty_months":12,"active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(4))
                .andExpect(jsonPath("$.active").value(true));
        mockMvc.perform(put("/api/v1/products/{id}", createdId)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expected_revision":3,"name":"Stale","specifications":{},
                                 "price":270000,"warranty_months":12,"active":true}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));

        // 4. Real PG V005 RBAC negative checks
        mockMvc.perform(post("/api/v1/products").header("Authorization", "Bearer " + whJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"NOPE-WH","brand_id":"%s","category_id":"%s","name":"Nope","specifications":{},"price":100,"warranty_months":12}
                                """.formatted(BRAND_ID, CATEGORY_ID)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/products/{id}", createdId).header("Authorization", "Bearer " + cashierJwt)
                        .queryParam("expected_revision", "4"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/pos/orders").header("Authorization", "Bearer " + managerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, EXISTING_PRODUCT_ID)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/inventory/receipts").header("Authorization", "Bearer " + catalogJwt)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/inventory/stock").header("Authorization", "Bearer " + catalogJwt)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void warehouseReceiveBatch_atomicValidationDuplicateOverRemainingIdempotencyAndCrossStore() throws Exception {
        String whJwt = tokenFor(SUB_WAREHOUSE_A);
        String catalogJwt = tokenFor(SUB_CATALOG);

        // Catalog manager blocked 403
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + catalogJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-SER-01\",\"imei\":null}]}"))
                .andExpect(status().isForbidden());

        // Cross-store Store B blocked 403
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_B)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-SER-01\",\"imei\":null}]}"))
                .andExpect(status().isForbidden());

        // Empty batch 422 / 400
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[]}"))
                .andExpect(status().isBadRequest());

        // Invalid IMEI rejected atomically
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-IMEI-BAD\",\"imei\":\"490154203237519\"}]}"))
                .andExpect(status().isUnprocessableEntity());

        // Duplicate serial in same batch rolled back atomically
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-DUP-01\",\"imei\":null},{\"serial\":\"P42-DUP-01\",\"imei\":null}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sasms.devices WHERE warehouse_id = ?", Integer.class, WH_A));

        // Successful receive of 2 of 3 expected items + idempotent replay
        UUID idemKey1 = UUID.randomUUID();
        String batchBody = "{\"devices\":[{\"serial\":\"P42-OK-01\",\"imei\":null},{\"serial\":\"P42-OK-02\",\"imei\":null}]}";
        String res1 = mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", idemKey1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received_count").value(2))
                .andReturn().getResponse().getContentAsString();
        String resReplay = mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", idemKey1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(objectMapper.readTree(res1).get("device_ids"), objectMapper.readTree(resReplay).get("device_ids"));

        // Over-remaining qty (remaining=1, try 2) rejected cleanly
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-OVER-01\",\"imei\":null},{\"serial\":\"P42-OVER-02\",\"imei\":null}]}"))
                .andExpect(status().isUnprocessableEntity());

        // DB duplicate serial P42-OK-01 rejected 409 DUPLICATE
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", GR_ITEM_A)
                        .header("Authorization", "Bearer " + whJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"devices\":[{\"serial\":\"P42-OK-01\",\"imei\":null}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"));
    }

    private static String tokenFor(String subject) {
        Instant now = Instant.now();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(subject)
                        .claim("aud", List.of(AUDIENCE))
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(300))
                        .build())).getTokenValue();
    }


    private static void cleanup(Connection conn) throws Exception {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    DELETE FROM sasms.audit_logs WHERE actor_id IN (
                        '42000000-0000-4000-8000-000000000001', '42000000-0000-4000-8000-000000000002',
                        '42000000-0000-4000-8000-000000000003', '42000000-0000-4000-8000-000000000004'
                    );
                    DELETE FROM sasms.inventory_movements WHERE warehouse_id IN ('42000000-0000-4000-8000-000000000201', '42000000-0000-4000-8000-000000000202');
                    DELETE FROM sasms.inventory_import_batches WHERE receipt_item_id IN ('42000000-0000-4000-8000-000000000602', '42000000-0000-4000-8000-000000000603');
                    DELETE FROM sasms.devices WHERE warehouse_id IN ('42000000-0000-4000-8000-000000000201', '42000000-0000-4000-8000-000000000202');
                    DELETE FROM sasms.goods_receipt_items WHERE id IN ('42000000-0000-4000-8000-000000000602', '42000000-0000-4000-8000-000000000603');
                    DELETE FROM sasms.goods_receipts WHERE id IN ('42000000-0000-4000-8000-000000000601', '42000000-0000-4000-8000-000000000604');
                    DELETE FROM sasms.purchase_order_items WHERE id IN ('42000000-0000-4000-8000-000000000502', '42000000-0000-4000-8000-000000000503');
                    DELETE FROM sasms.purchase_orders WHERE id IN ('42000000-0000-4000-8000-000000000501', '42000000-0000-4000-8000-000000000504');
                    DELETE FROM sasms.suppliers WHERE id = '42000000-0000-4000-8000-000000000401';
                    DELETE FROM sasms.products WHERE brand_id = '42000000-0000-4000-8000-000000000301';
                    DELETE FROM sasms.categories WHERE id = '42000000-0000-4000-8000-000000000302';
                    DELETE FROM sasms.brands WHERE id = '42000000-0000-4000-8000-000000000301';
                    DELETE FROM sasms.user_roles WHERE user_id IN (
                        '42000000-0000-4000-8000-000000000001', '42000000-0000-4000-8000-000000000002',
                        '42000000-0000-4000-8000-000000000003', '42000000-0000-4000-8000-000000000004'
                    );
                    DELETE FROM sasms.warehouses WHERE id IN ('42000000-0000-4000-8000-000000000201', '42000000-0000-4000-8000-000000000202');
                    DELETE FROM sasms.stores WHERE id IN ('42000000-0000-4000-8000-000000000101', '42000000-0000-4000-8000-000000000102');
                    DELETE FROM sasms.users WHERE id IN (
                        '42000000-0000-4000-8000-000000000001', '42000000-0000-4000-8000-000000000002',
                        '42000000-0000-4000-8000-000000000003', '42000000-0000-4000-8000-000000000004'
                    );
                    """);
        }
    }

    private static void seed(Connection conn) throws Exception {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO sasms.stores(id, code, name, address, is_active) VALUES
                        ('42000000-0000-4000-8000-000000000101', 'P42-A', 'Store A', 'Addr A', true),
                        ('42000000-0000-4000-8000-000000000102', 'P42-B', 'Store B', 'Addr B', true);
                    INSERT INTO sasms.warehouses(id, store_id, code, name) VALUES
                        ('42000000-0000-4000-8000-000000000201', '42000000-0000-4000-8000-000000000101', 'P42-WH-A', 'WH A'),
                        ('42000000-0000-4000-8000-000000000202', '42000000-0000-4000-8000-000000000102', 'P42-WH-B', 'WH B');
                    INSERT INTO sasms.brands(id, name) VALUES ('42000000-0000-4000-8000-000000000301', 'Brand P42');
                    INSERT INTO sasms.categories(id, name) VALUES ('42000000-0000-4000-8000-000000000302', 'Cat P42');
                    INSERT INTO sasms.products(id, sku, brand_id, category_id, name, specifications, list_price, warranty_months, is_active) VALUES
                        ('42000000-0000-4000-8000-000000000701', 'P42-BASE-01', '42000000-0000-4000-8000-000000000301', '42000000-0000-4000-8000-000000000302', 'Base P42', '{}'::jsonb, 1000000.00, 12, true);
                    INSERT INTO sasms.users(id, email, full_name, auth_subject, is_active) VALUES
                        ('42000000-0000-4000-8000-000000000001', 'p42-cat@sasms.test', 'P42 Catalog', 'urn:sasms:p42-it:catalog', true),
                        ('42000000-0000-4000-8000-000000000002', 'p42-wh@sasms.test', 'P42 Warehouse', 'urn:sasms:p42-it:warehouse-a', true),
                        ('42000000-0000-4000-8000-000000000003', 'p42-cash@sasms.test', 'P42 Cashier', 'urn:sasms:p42-it:cashier-a', true),
                        ('42000000-0000-4000-8000-000000000004', 'p42-mgr@sasms.test', 'P42 Manager', 'urn:sasms:p42-it:manager-a', true);
                    INSERT INTO sasms.user_roles(user_id, role_code, store_id) VALUES
                        ('42000000-0000-4000-8000-000000000001', 'CATALOG_MANAGER', NULL),
                        ('42000000-0000-4000-8000-000000000002', 'WAREHOUSE_STAFF', '42000000-0000-4000-8000-000000000101'),
                        ('42000000-0000-4000-8000-000000000003', 'CASHIER', '42000000-0000-4000-8000-000000000101'),
                        ('42000000-0000-4000-8000-000000000004', 'STORE_MANAGER', '42000000-0000-4000-8000-000000000101');
                    INSERT INTO sasms.suppliers(id, code, name) VALUES ('42000000-0000-4000-8000-000000000401', 'P42-SUP', 'P42 Sup');
                    INSERT INTO sasms.purchase_orders(id, code, supplier_id, warehouse_id, status, created_by) VALUES
                        ('42000000-0000-4000-8000-000000000501', 'P42-PO-A', '42000000-0000-4000-8000-000000000401', '42000000-0000-4000-8000-000000000201', 'APPROVED', '42000000-0000-4000-8000-000000000002'),
                        ('42000000-0000-4000-8000-000000000504', 'P42-PO-B', '42000000-0000-4000-8000-000000000401', '42000000-0000-4000-8000-000000000202', 'APPROVED', '42000000-0000-4000-8000-000000000002');
                    INSERT INTO sasms.purchase_order_items(id, purchase_order_id, product_id, quantity, unit_cost) VALUES
                        ('42000000-0000-4000-8000-000000000502', '42000000-0000-4000-8000-000000000501', '42000000-0000-4000-8000-000000000701', 3, 500000.00),
                        ('42000000-0000-4000-8000-000000000503', '42000000-0000-4000-8000-000000000504', '42000000-0000-4000-8000-000000000701', 3, 500000.00);
                    INSERT INTO sasms.goods_receipts(id, code, purchase_order_id, warehouse_id, status, received_by) VALUES
                        ('42000000-0000-4000-8000-000000000601', 'P42-GR-01', '42000000-0000-4000-8000-000000000501', '42000000-0000-4000-8000-000000000201', 'OPEN', '42000000-0000-4000-8000-000000000002'),
                        ('42000000-0000-4000-8000-000000000604', 'P42-GR-02', '42000000-0000-4000-8000-000000000504', '42000000-0000-4000-8000-000000000202', 'OPEN', '42000000-0000-4000-8000-000000000002');
                    INSERT INTO sasms.goods_receipt_items(id, receipt_id, purchase_order_id, purchase_order_item_id, product_id, quantity) VALUES
                        ('42000000-0000-4000-8000-000000000602', '42000000-0000-4000-8000-000000000601', '42000000-0000-4000-8000-000000000501', '42000000-0000-4000-8000-000000000502', '42000000-0000-4000-8000-000000000701', 3),
                        ('42000000-0000-4000-8000-000000000603', '42000000-0000-4000-8000-000000000604', '42000000-0000-4000-8000-000000000504', '42000000-0000-4000-8000-000000000503', '42000000-0000-4000-8000-000000000701', 3);
                    """);
        }
    }
}
