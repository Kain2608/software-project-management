package com.smartelectronicsupermarket.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.catalog.data.BrandRecord;
import com.smartelectronicsupermarket.catalog.data.CatalogMetadataDataAccess;
import com.smartelectronicsupermarket.catalog.data.CategoryRecord;
import com.smartelectronicsupermarket.catalog.data.ProductCatalogDataAccess;
import com.smartelectronicsupermarket.catalog.data.ProductCatalogRecord;
import com.smartelectronicsupermarket.inventory.data.InventoryBatchDataAccess;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptDataAccess;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptItemRecord;
import com.smartelectronicsupermarket.inventory.receipt.data.GoodsReceiptRecord;
import com.smartelectronicsupermarket.inventory.stock.data.InventoryStockDataAccess;
import com.smartelectronicsupermarket.inventory.stock.data.InventoryStockRecord;
import com.smartelectronicsupermarket.pos.order.data.CatalogProductRecord;
import com.smartelectronicsupermarket.pos.order.data.PosOrderDataAccess;
import com.smartelectronicsupermarket.pos.order.data.PosOrderRecord;
import com.smartelectronicsupermarket.pos.payment.data.PosPaymentDataAccess;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.security.config.SasmsJwtDecoderFactory;
import com.smartelectronicsupermarket.security.config.SasmsJwtProperties;
import com.smartelectronicsupermarket.security.identity.ActorIdentityResolver;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.ExternalIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.PermissionDeniedDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Full Spring Security + RSA JWT + V005 RBAC enforcement matrix across Catalog, Warehouse/Inventory, and POS routes.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "sasms.jwt.issuer=https://issuer.phase42.test",
        "sasms.jwt.audience=sasms-api",
        "sasms.jwt.jwks-uri=https://issuer.phase42.test/.well-known/jwks.json",
        "sasms.features.pos-order-api.enabled=true",
        "sasms.features.pos-cash-payment-api.enabled=true"
})
@Import(Phase42RbacMatrixSecurityIntegrationTest.TestSecurityBeans.class)
class Phase42RbacMatrixSecurityIntegrationTest {

    private static final String ISSUER = "https://issuer.phase42.test";
    private static final String AUDIENCE = "sasms-api";

    private static final UUID STORE_A = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID STORE_B = UUID.fromString("00000000-0000-4000-8000-000000000099");
    private static final UUID WH_A = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID WH_B = UUID.fromString("00000000-0000-4000-8000-000000000098");

    private static final UUID BRAND_ID = UUID.fromString("00000000-0000-4000-8000-000000000020");
    private static final UUID CATEGORY_ID = UUID.fromString("00000000-0000-4000-8000-000000000021");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-4000-8000-000000000030");
    private static final UUID RECEIPT_ID_A = UUID.fromString("00000000-0000-4000-8000-000000000060");
    private static final UUID RECEIPT_ITEM_A = UUID.fromString("00000000-0000-4000-8000-000000000061");
    private static final UUID RECEIPT_ITEM_B = UUID.fromString("00000000-0000-4000-8000-000000000062");
    private static final UUID ORDER_A_ID = UUID.fromString("00000000-0000-4000-8000-000000000070");

    private static final UUID ACTOR_CATALOG = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ACTOR_WAREHOUSE_A = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID ACTOR_CASHIER_A = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID ACTOR_MANAGER_A = UUID.fromString("10000000-0000-4000-8000-000000000004");

    private static final String SUB_CATALOG = "urn:sasms:test:catalog.demo";
    private static final String SUB_WAREHOUSE_A = "urn:sasms:test:warehouse.demo";
    private static final String SUB_CASHIER_A = "urn:sasms:test:cashier.demo";
    private static final String SUB_MANAGER_A = "urn:sasms:test:manager.demo";

    private static final Map<UUID, Set<String>> ROLE_PERMS = Map.of(
            ACTOR_CATALOG, Set.of("catalog.read", "catalog.write"),
            ACTOR_WAREHOUSE_A, Set.of("catalog.read", "inventory.read", "inventory.receive", "sales.read"),
            ACTOR_CASHIER_A, Set.of("catalog.read", "inventory.read", "sales.read", "sales.checkout", "payments.read", "ai.use"),
            ACTOR_MANAGER_A, Set.of("catalog.read", "inventory.read", "inventory.adjust", "sales.read", "sales.approve", "payments.read", "payments.refund", "warranty.manage", "reports.read")
    );

    private static final RSAPublicKey PUBLIC_KEY;
    private static final JwtEncoder ENCODER;
    private static final JwtEncoder WRONG_KEY_ENCODER;
    private static final JwtDecoder DECODER;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            PUBLIC_KEY = (RSAPublicKey) keyPair.getPublic();
            ENCODER = NimbusJwtEncoder.withKeyPair(PUBLIC_KEY, (RSAPrivateKey) keyPair.getPrivate()).build();

            KeyPair forged = generator.generateKeyPair();
            WRONG_KEY_ENCODER = NimbusJwtEncoder.withKeyPair(
                    (RSAPublicKey) forged.getPublic(), (RSAPrivateKey) forged.getPrivate()).build();

            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(PUBLIC_KEY)
                    .signatureAlgorithm(SignatureAlgorithm.RS256)
                    .build();
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    new JwtTimestampValidator(),
                    new JwtIssuerValidator(ISSUER),
                    new JwtClaimValidator<List<String>>(
                            "aud", aud -> aud != null && aud.contains(AUDIENCE))));
            DECODER = decoder;
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @Autowired
    private WebApplicationContext applicationContext;

    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ActorIdentityResolver actorIdentityResolver;

    @MockitoBean
    private PermissionChecker permissionChecker;

    @MockitoBean
    private CatalogMetadataDataAccess catalogMetadataDataAccess;

    @MockitoBean
    private ProductCatalogDataAccess productCatalogDataAccess;

    @MockitoBean
    private GoodsReceiptDataAccess goodsReceiptDataAccess;

    @MockitoBean
    private InventoryBatchDataAccess inventoryBatchDataAccess;

    @MockitoBean
    private InventoryStockDataAccess inventoryStockDataAccess;

    @MockitoBean
    private PosOrderDataAccess posOrderDataAccess;

    @MockitoBean
    private PosPaymentDataAccess posPaymentDataAccess;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(applicationContext)
                .apply(springSecurity())
                .build();

        when(actorIdentityResolver.resolve(new ExternalIdentity(ISSUER, SUB_CATALOG)))
                .thenReturn(Optional.of(new AuthenticatedActor(ACTOR_CATALOG)));
        when(actorIdentityResolver.resolve(new ExternalIdentity(ISSUER, SUB_WAREHOUSE_A)))
                .thenReturn(Optional.of(new AuthenticatedActor(ACTOR_WAREHOUSE_A)));
        when(actorIdentityResolver.resolve(new ExternalIdentity(ISSUER, SUB_CASHIER_A)))
                .thenReturn(Optional.of(new AuthenticatedActor(ACTOR_CASHIER_A)));
        when(actorIdentityResolver.resolve(new ExternalIdentity(ISSUER, SUB_MANAGER_A)))
                .thenReturn(Optional.of(new AuthenticatedActor(ACTOR_MANAGER_A)));

        when(permissionChecker.hasPermission(any(), any(), any())).thenAnswer(inv -> {
            UUID actorId = inv.getArgument(0);
            String perm = inv.getArgument(1);
            UUID storeId = inv.getArgument(2);
            return checkV005Permission(actorId, perm, storeId);
        });

        ProductCatalogRecord sampleProduct = new ProductCatalogRecord(
                PRODUCT_ID, "DEMO-HDMI-3M", BRAND_ID, CATEGORY_ID, "Cáp HDMI 4K 3m DEMO",
                "{\"length_m\":3,\"resolution\":\"4K\"}", new BigDecimal("270000.00"), 12, false, 1,
                OffsetDateTime.parse("2026-11-29T13:39:48+00:00"));
        when(catalogMetadataDataAccess.listBrands()).thenReturn(List.of(new BrandRecord(BRAND_ID, "Hãng DEMO")));
        when(catalogMetadataDataAccess.listCategories()).thenReturn(List.of(new CategoryRecord(CATEGORY_ID, null, "Phụ kiện")));
        when(productCatalogDataAccess.findById(PRODUCT_ID)).thenReturn(Optional.of(sampleProduct));
        when(productCatalogDataAccess.listProducts(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(sampleProduct));
        when(productCatalogDataAccess.listProducts(any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(sampleProduct));
        when(productCatalogDataAccess.createProduct(any(), any(), any(), any(), any(), any(), any(), anyInt()))
                .thenAnswer(inv -> {
                    UUID actorId = inv.getArgument(0);
                    if (!checkV005Permission(actorId, "catalog.write", null)) {
                        throw deniedSql("catalog.write denied");
                    }
                    return PRODUCT_ID;
                });
        when(productCatalogDataAccess.updateProduct(any(), any(), anyInt(), any(), any(), any(), anyInt(), anyBoolean()))
                .thenAnswer(inv -> {
                    UUID actorId = inv.getArgument(0);
                    if (!checkV005Permission(actorId, "catalog.write", null)) {
                        throw deniedSql("catalog.write denied");
                    }
                    return inv.<Integer>getArgument(2) + 1;
                });

        when(goodsReceiptDataAccess.findWarehouseStoreId(WH_A)).thenReturn(Optional.of(STORE_A));
        when(goodsReceiptDataAccess.findWarehouseStoreId(WH_B)).thenReturn(Optional.of(STORE_B));
        when(goodsReceiptDataAccess.hasAnyReceiveScope(ACTOR_WAREHOUSE_A)).thenReturn(true);
        when(goodsReceiptDataAccess.hasAnyReceiveScope(ACTOR_CATALOG)).thenReturn(false);
        when(goodsReceiptDataAccess.hasAnyReceiveScope(ACTOR_CASHIER_A)).thenReturn(false);
        when(goodsReceiptDataAccess.hasAnyReceiveScope(ACTOR_MANAGER_A)).thenReturn(false);
        when(goodsReceiptDataAccess.listReceipts(eq(ACTOR_WAREHOUSE_A), eq(WH_A), eq("OPEN"), anyInt(), anyInt()))
                .thenReturn(List.of(new GoodsReceiptRecord(
                        RECEIPT_ID_A, "DEMO-GR-001", "OPEN", WH_A, "WH-HN", "Kho HN", STORE_A,
                        "PO-01", "Nhà cung cấp DEMO", OffsetDateTime.now(),
                        List.of(new GoodsReceiptItemRecord(RECEIPT_ITEM_A, RECEIPT_ID_A, PRODUCT_ID, "DEMO-HDMI", "Cáp HDMI", 100, 7, 93)))));

        when(inventoryBatchDataAccess.receiveDeviceBatch(any(), any(), any(), any())).thenAnswer(inv -> {
            UUID itemId = inv.getArgument(0);
            UUID actorId = inv.getArgument(3);
            UUID scopeStore = RECEIPT_ITEM_A.equals(itemId) ? STORE_A : STORE_B;
            if (!checkV005Permission(actorId, "inventory.receive", scopeStore)) {
                throw deniedSql("inventory.receive denied");
            }
            return new UUID[] { UUID.randomUUID() };
        });

        when(inventoryStockDataAccess.listStock(any(), any(), any(), anyInt(), anyInt())).thenAnswer(inv -> {
            UUID actorId = inv.getArgument(0);
            UUID wh = inv.getArgument(1);
            UUID scopeStore = WH_B.equals(wh) ? STORE_B : STORE_A;
            if (!checkV005Permission(actorId, "inventory.read", scopeStore)) {
                return List.of();
            }
            return List.of(new InventoryStockRecord(PRODUCT_ID, WH_A, 10, 9, 1));
        });

        when(posOrderDataAccess.hasCheckoutPermission(any(), any())).thenAnswer(inv ->
                checkV005Permission(inv.getArgument(0), "sales.checkout", inv.getArgument(1)));
        when(posOrderDataAccess.isWarehouseInStore(WH_A, STORE_A)).thenReturn(true);
        when(posOrderDataAccess.findOrderByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(posOrderDataAccess.findActiveProduct(PRODUCT_ID))
                .thenReturn(new CatalogProductRecord(PRODUCT_ID, "DEMO-TV", "Smart TV", new BigDecimal("12000000"), true));

        when(posPaymentDataAccess.findOrderById(ORDER_A_ID)).thenReturn(Optional.of(
                new PosOrderRecord(ORDER_A_ID, "POS-01", UUID.randomUUID(), STORE_A, WH_A, null,
                        "POS", "RESERVED", new BigDecimal("12000000"), ACTOR_CASHIER_A, Instant.now(), null)));
        when(posPaymentDataAccess.hasCheckoutPermission(any(), any())).thenAnswer(inv ->
                checkV005Permission(inv.getArgument(0), "sales.checkout", inv.getArgument(1)));
    }

    private static boolean checkV005Permission(UUID actorId, String perm, UUID storeId) {
        if (!ROLE_PERMS.getOrDefault(actorId, Set.of()).contains(perm)) {
            return false;
        }
        if (ACTOR_CATALOG.equals(actorId)) {
            return true; // Global scope per V005
        }
        return STORE_A.equals(storeId);
    }

    private static PermissionDeniedDataAccessException deniedSql(String msg) {
        return new PermissionDeniedDataAccessException(msg, new SQLException(msg, "42501"));
    }

    @Test
    void catalogManager_allowedCatalogApisAndDeniedInventoryAndPos() throws Exception {
        String token = validToken(SUB_CATALOG);

        mockMvc.perform(get("/api/v1/products").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1));
        mockMvc.perform(get("/api/v1/brands").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/products").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(createProductBody()))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(updateProductBody()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + token)
                        .queryParam("expected_revision", "1"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", RECEIPT_ITEM_A)
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiveBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/inventory/receipts").header("Authorization", "Bearer " + token)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isForbidden());
        // Stock endpoint returns empty concealed list (200 []) per Sprint 1 SQL row concealment design
        mockMvc.perform(get("/api/v1/inventory/stock").header("Authorization", "Bearer " + token)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mockMvc.perform(post("/api/v1/pos/orders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(createPosOrderBody()))
                .andExpect(status().isForbidden());
    }

    @Test
    void warehouseStaff_allowedOwnStoreInventoryAndDeniedCrossStoreAndCatalogWrite() throws Exception {
        String token = validToken(SUB_WAREHOUSE_A);

        mockMvc.perform(get("/api/v1/inventory/receipts").header("Authorization", "Bearer " + token)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].code").value("DEMO-GR-001"));
        mockMvc.perform(get("/api/v1/inventory/stock").header("Authorization", "Bearer " + token)
                        .queryParam("warehouse_id", WH_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", RECEIPT_ITEM_A)
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiveBody()))
                .andExpect(status().isOk());

        // Cross-store isolation
        mockMvc.perform(get("/api/v1/inventory/receipts").header("Authorization", "Bearer " + token)
                        .queryParam("warehouse_id", WH_B.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", RECEIPT_ITEM_B)
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiveBody()))
                .andExpect(status().isForbidden());

        // Denied catalog write
        mockMvc.perform(post("/api/v1/products").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(createProductBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(updateProductBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + token)
                        .queryParam("expected_revision", "1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cashierAndStoreManager_enforcedAgainstUnauthorizedCatalogInventoryAndCheckout() throws Exception {
        String cashierToken = validToken(SUB_CASHIER_A);
        mockMvc.perform(post("/api/v1/products").header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createProductBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content(updateProductBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/products/{id}", PRODUCT_ID).header("Authorization", "Bearer " + cashierToken)
                        .queryParam("expected_revision", "1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", RECEIPT_ITEM_A)
                        .header("Authorization", "Bearer " + cashierToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(receiveBody()))
                .andExpect(status().isForbidden());

        String managerToken = validToken(SUB_MANAGER_A);
        mockMvc.perform(post("/api/v1/pos/orders").header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createPosOrderBody()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/pos/orders/{id}/payments/cash", ORDER_A_ID)
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":12000000}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void authentication_missingExpiredAndForgedTokensFailClosed401() throws Exception {
        mockMvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/inventory/receipt-items/{id}/device-batches", RECEIPT_ITEM_A)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(receiveBody()))
                .andExpect(status().isUnauthorized());

        Instant past = Instant.now().minusSeconds(600);
        String expired = ENCODER.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(SUB_CATALOG)
                        .claim("aud", List.of(AUDIENCE))
                        .issuedAt(past.minusSeconds(300))
                        .expiresAt(past)
                        .build())).getTokenValue();
        mockMvc.perform(get("/api/v1/products").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        Instant now = Instant.now();
        String forged = WRONG_KEY_ENCODER.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(SUB_CATALOG)
                        .claim("aud", List.of(AUDIENCE))
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(300))
                        .build())).getTokenValue();
        mockMvc.perform(get("/api/v1/products").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    private static String validToken(String subject) {
        Instant now = Instant.now();
        return ENCODER.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(subject)
                        .claim("aud", List.of(AUDIENCE))
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(300))
                        .build())).getTokenValue();
    }

    private static String createProductBody() {
        return """
                {"sku":"TEST-01","brand_id":"%s","category_id":"%s","name":"SP Test",
                 "specifications":{"length_m":3},"price":250000,"warranty_months":12}
                """.formatted(BRAND_ID, CATEGORY_ID);
    }

    private static String updateProductBody() {
        return """
                {"expected_revision":1,"name":"SP Test","specifications":{"length_m":3},
                 "price":270000,"warranty_months":12,"active":true}
                """;
    }

    private static String receiveBody() {
        return "{\"devices\":[{\"serial\":\"SER-001\",\"imei\":null}]}";
    }

    private static String createPosOrderBody() {
        return """
                {"store_id":"%s","warehouse_id":"%s","items":[{"product_id":"%s","quantity":1}]}
                """.formatted(STORE_A, WH_A, PRODUCT_ID);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestSecurityBeans {

        @Bean
        @Primary
        SasmsJwtDecoderFactory testJwtDecoderFactory() {
            return new SasmsJwtDecoderFactory() {
                @Override
                public JwtDecoder create(SasmsJwtProperties properties) {
                    properties.validateConfigurationState();
                    return DECODER;
                }
            };
        }
    }
}
