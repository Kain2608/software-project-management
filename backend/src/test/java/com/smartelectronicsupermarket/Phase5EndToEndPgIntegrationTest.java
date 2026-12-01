package com.smartelectronicsupermarket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.smartelectronicsupermarket.sms.SmsOutboxWorker;
import com.smartelectronicsupermarket.sms.SmsResult;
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
import java.time.temporal.ChronoUnit;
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
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full End-to-End Phase 5 integration test against an isolated ephemeral PG16 database
 * with V001-V008 + sasms_app + sasms_sms_worker grants. Never connects to sasms_demo.
 */
@SpringBootTest
@Import({IsolatedPostgres.RuntimeConfiguration.class,
        com.smartelectronicsupermarket.online.controller.SandboxPaymentTestConfiguration.class})
@ActiveProfiles({"postgresql", "phase5-sandbox-test"})
@EnabledIfEnvironmentVariable(named = "SASMS_P5_PG_IT_ENABLED", matches = "(?i)true")
class Phase5EndToEndPgIntegrationTest {

    private static final String ENABLE_ENV = "SASMS_P5_PG_IT_ENABLED";
    private static final String ISSUER = "https://idp.sasms.p5.test";
    private static final String AUDIENCE = "sasms-api";

    private static final UUID STORE_A = UUID.fromString("55000000-0000-4000-8000-000000000101");
    private static final UUID STORE_B = UUID.fromString("55000000-0000-4000-8000-000000000102");
    private static final UUID WH_A = UUID.fromString("55000000-0000-4000-8000-000000000201");
    private static final UUID WH_B = UUID.fromString("55000000-0000-4000-8000-000000000202");

    private static final UUID BRAND_ID = UUID.fromString("55000000-0000-4000-8000-000000000301");
    private static final UUID CATEGORY_ID = UUID.fromString("55000000-0000-4000-8000-000000000302");
    private static final UUID SUPPLIER_ID = UUID.fromString("55000000-0000-4000-8000-000000000401");
    private static final UUID PO_ID = UUID.fromString("55000000-0000-4000-8000-000000000501");
    private static final UUID GR_ID = UUID.fromString("55000000-0000-4000-8000-000000000601");

    private static final UUID PROD_TV_24M = UUID.fromString("55000000-0000-4000-8000-000000000701");
    private static final UUID PROD_ACC_NO_INSTALL = UUID.fromString("55000000-0000-4000-8000-000000000702");
    private static final UUID PROD_INACTIVE_INST = UUID.fromString("55000000-0000-4000-8000-000000000703");

    private static final UUID PO_ITEM_TV = UUID.fromString("55000000-0000-4000-8000-000000000511");
    private static final UUID PO_ITEM_ACC = UUID.fromString("55000000-0000-4000-8000-000000000512");
    private static final UUID GR_ITEM_TV = UUID.fromString("55000000-0000-4000-8000-000000000611");
    private static final UUID GR_ITEM_ACC = UUID.fromString("55000000-0000-4000-8000-000000000612");

    private static final UUID DEV_TV_1 = UUID.fromString("55000000-0000-4000-8000-000000000801");
    private static final UUID DEV_TV_2 = UUID.fromString("55000000-0000-4000-8000-000000000802");
    private static final UUID DEV_ACC_1 = UUID.fromString("55000000-0000-4000-8000-000000000803");
    private static final UUID DEV_ACC_2 = UUID.fromString("55000000-0000-4000-8000-000000000804");

    private static final UUID CUSTOMER_ID = UUID.fromString("55000000-0000-4000-8000-000000000901");

    private static final UUID ACTOR_CASHIER = UUID.fromString("55000000-0000-4000-8000-000000000001");
    private static final UUID ACTOR_MANAGER = UUID.fromString("55000000-0000-4000-8000-000000000002");
    private static final UUID ACTOR_DISPATCHER = UUID.fromString("55000000-0000-4000-8000-000000000003");
    private static final UUID ACTOR_TECH_1 = UUID.fromString("55000000-0000-4000-8000-000000000004");
    private static final UUID ACTOR_TECH_2 = UUID.fromString("55000000-0000-4000-8000-000000000005");
    private static final UUID ACTOR_CSKH = UUID.fromString("55000000-0000-4000-8000-000000000006");
    private static final UUID ACTOR_DISPATCHER_B = UUID.fromString("55000000-0000-4000-8000-000000000007");
    private static final UUID ACTOR_WH = UUID.fromString("55000000-0000-4000-8000-000000000008");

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
        IsolatedPostgres.register(registry, IsolatedPostgres.Target.PHASE5);
        ensureJwksStarted();
        registry.add("sasms.jwt.issuer", () -> ISSUER);
        registry.add("sasms.jwt.audience", () -> AUDIENCE);
        registry.add("sasms.jwt.jwks-uri", () -> jwksUri);
        registry.add("sasms.features.pos-order-api.enabled", () -> "true");
        registry.add("sasms.features.pos-serial-api.enabled", () -> "true");
        registry.add("sasms.features.pos-cash-payment-api.enabled", () -> "true");
        registry.add("sasms.features.order-management-api.enabled", () -> "true");
        registry.add("sasms.features.online-order-api.enabled", () -> "true");
        registry.add("sasms.features.online-payment-sandbox.enabled", () -> "true");
        registry.add("sasms.features.logistics-api.enabled", () -> "true");
        registry.add("sasms.features.warranty-api.enabled", () -> "true");
        registry.add("sasms.features.sms-outbox-api.enabled", () -> "true");
        registry.add("sasms.sms.mode", () -> "MOCK");
    }

    private static synchronized void ensureJwksStarted() {
        if (jwksServer != null) return;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair kp = generator.generateKeyPair();
            RSAKey jwk = new RSAKey.Builder((RSAPublicKey) kp.getPublic())
                    .privateKey((RSAPrivateKey) kp.getPrivate())
                    .keyID("p5-it-key")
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
    static void seedIsolatedDb() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv(ENABLE_ENV)));

        try (Connection conn = IsolatedPostgres.configured(IsolatedPostgres.Target.PHASE5).adminConnection()) {
            conn.setAutoCommit(false);
            try {
                seed(conn);
                conn.commit();
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    @AfterAll
    static void stopJwks() {
        if (jwksServer != null) {
            jwksServer.stop(0);
            jwksServer = null;
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(applicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void completePhase5EndToEndWorkflowWithRealPostgresqlAndWorker() throws Exception {
        String cashierJwt = issueJwt("urn:sasms:p5-it:cashier");
        String managerJwt = issueJwt("urn:sasms:p5-it:manager");
        String dispatcherJwt = issueJwt("urn:sasms:p5-it:dispatcher");
        String dispatcherBJwt = issueJwt("urn:sasms:p5-it:dispatcher-b");
        String tech1Jwt = issueJwt("urn:sasms:p5-it:tech1");
        String tech2Jwt = issueJwt("urn:sasms:p5-it:tech2");
        String cskhJwt = issueJwt("urn:sasms:p5-it:cskh");

        // 1. Offline/inactive & short-stock validation
        mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                                 "items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_INACTIVE_INST)))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                                 "items":[{"product_id":"%s","quantity":5}]}
                                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_TV_24M)))
                .andExpect(status().isConflict());

        // 2. Staff-assisted ONLINE order with 30m hold + idempotency replay
        UUID idem1 = UUID.randomUUID();
        String createOnlineBody = """
                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                 "items":[{"product_id":"%s","quantity":1}]}
                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_TV_24M);
        MvcResult createOnlineRes = mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .header("Idempotency-Key", idem1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOnlineBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("ONLINE"))
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.total_amount").value(12000000))
                .andReturn();
        JsonNode order1Json = objectMapper.readTree(createOnlineRes.getResponse().getContentAsString());
        UUID order1Id = UUID.fromString(order1Json.get("order_id").asText());
        Instant holdExpires = Instant.parse(order1Json.get("hold_expires_at").asText());
        assertTrue(holdExpires.isAfter(Instant.now().plus(25, ChronoUnit.MINUTES)));

        // Idempotent replay
        mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .header("Idempotency-Key", idem1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOnlineBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.order_id").value(order1Id.toString()));
        mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .header("Idempotency-Key", idem1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOnlineBody.replace("\"quantity\":1", "\"quantity\":2")))
                .andExpect(status().isConflict());

        // 3. Initiate PENDING sandbox payment, assert cancel/expire blocked while PENDING
        MvcResult initRes = mockMvc.perform(post("/api/v1/online/assisted-orders/{id}/payments/sandbox/initiate", order1Id)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"BANK_TRANSFER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.payment_status").value("PENDING"))
                .andExpect(jsonPath("$.simulated").value(true))
                .andReturn();
        UUID payment1Id = UUID.fromString(objectMapper.readTree(initRes.getResponse().getContentAsString())
                .get("payment_id").asText());

        // Cancel blocked while PENDING payment exists
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", order1Id)
                        .header("Authorization", "Bearer " + cashierJwt))
                .andExpect(status().isUnprocessableContent());

        // Race both duplicate callbacks with the order routines on the same advisory lock.
        var paymentRace = new java.util.concurrent.CyclicBarrier(4);
        java.util.concurrent.Callable<Boolean> capture = () -> {
            paymentRace.await(5, java.util.concurrent.TimeUnit.SECONDS);
            var result = mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback",
                            order1Id, payment1Id)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CAPTURED\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.order_status").value("PAID"))
                    .andExpect(jsonPath("$.payment_status").value("CAPTURED"))
                    .andExpect(jsonPath("$.invoice_number").isString())
                    .andReturn();
            return objectMapper.readTree(result.getResponse().getContentAsString())
                    .get("idempotent_replay").asBoolean();
        };
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(capture);
            var second = executor.submit(capture);
            var cancel = executor.submit(() -> {
                paymentRace.await(5, java.util.concurrent.TimeUnit.SECONDS);
                mockMvc.perform(post("/api/v1/orders/{id}/cancel", order1Id)
                                .header("Authorization", "Bearer " + cashierJwt))
                        .andExpect(status().isUnprocessableContent());
                return null;
            });
            var expire = executor.submit(() -> {
                paymentRace.await(5, java.util.concurrent.TimeUnit.SECONDS);
                mockMvc.perform(post("/api/v1/orders/{id}/expire", order1Id)
                                .header("Authorization", "Bearer " + cashierJwt))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.expired").value(false));
                return null;
            });
            assertTrue(first.get(15, java.util.concurrent.TimeUnit.SECONDS)
                    ^ second.get(15, java.util.concurrent.TimeUnit.SECONDS));
            cancel.get(15, java.util.concurrent.TimeUnit.SECONDS);
            expire.get(15, java.util.concurrent.TimeUnit.SECONDS);
        }

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sasms.payments WHERE order_id = ? AND status = 'CAPTURED'",
                Integer.class, order1Id));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sasms.invoices WHERE order_id = ?", Integer.class, order1Id));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sasms.inventory_movements WHERE kind = 'SALE' AND order_id = ?", Integer.class, order1Id));

        // 4. Online Order #2: FAILED / TIMEOUT payment releases inventory only upon cancel
        MvcResult failOrderRes = mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                                 "items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_TV_24M)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID order2Id = UUID.fromString(objectMapper.readTree(failOrderRes.getResponse().getContentAsString())
                .get("order_id").asText());
        MvcResult init2Res = mockMvc.perform(post("/api/v1/online/assisted-orders/{id}/payments/sandbox/initiate", order2Id)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"CARD\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID payment2Id = UUID.fromString(objectMapper.readTree(init2Res.getResponse().getContentAsString())
                .get("payment_id").asText());
        try (var conn = IsolatedPostgres.configured(IsolatedPostgres.Target.PHASE5).adminConnection();
             var statement = conn.prepareStatement("UPDATE sasms.sales_orders SET hold_expires_at = clock_timestamp() WHERE id = ?")) {
            statement.setObject(1, order2Id);
            assertEquals(1, statement.executeUpdate());
        }
        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", order2Id, payment2Id)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CAPTURED\"}"))
                .andExpect(status().isConflict());
        assertEquals("PENDING", jdbcTemplate.queryForObject("SELECT status FROM sasms.payments WHERE id = ?",
                String.class, payment2Id));

        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", order2Id, payment2Id)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"TIMEOUT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment_status").value("FAILED"))
                .andExpect(jsonPath("$.order_status").value("RESERVED"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", order2Id)
                        .header("Authorization", "Bearer " + cashierJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM sasms.inventory_movements WHERE order_id = ? AND kind = 'RELEASE'",
                Integer.class, order2Id));

        // 5. Cross-store Store B dispatcher sees ZERO Store A orders
        mockMvc.perform(get("/api/v1/logistics/pending-orders")
                        .header("Authorization", "Bearer " + dispatcherBJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));

        // Dispatcher A schedules Order 1 with Technician 1
        Instant start1 = Instant.now().plus(2, ChronoUnit.HOURS);
        Instant end1 = start1.plus(1, ChronoUnit.HOURS);
        MvcResult schedRes = mockMvc.perform(post("/api/v1/logistics/deliveries")
                        .header("Authorization", "Bearer " + dispatcherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"order_id":"%s","technician_id":"%s","scheduled_start":"%s",
                                 "scheduled_end":"%s","address":"100 Nguyen Trai, Ha Noi"}
                                """.formatted(order1Id, ACTOR_TECH_1, start1, end1)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID del1Id = UUID.fromString(objectMapper.readTree(schedRes.getResponse().getContentAsString())
                .get("delivery_id").asText());

        // Unrelated Tech 2 cannot record result for Tech 1's delivery -> 403
        mockMvc.perform(post("/api/v1/logistics/deliveries/{id}/result", del1Id)
                        .header("Authorization", "Bearer " + tech2Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"COMPLETED\",\"evidence_reference\":\"BB-FAKE\"}"))
                .andExpect(status().isForbidden());

        // Warranty cannot activate before installation COMPLETED -> 422
        UUID tvDeviceId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT device_id::text FROM sasms.order_devices WHERE order_id = ? AND active LIMIT 1",
                String.class, order1Id));
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + cskhJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + tvDeviceId + "\"}"))
                .andExpect(status().isUnprocessableContent());

        // Tech 1 records FAILED on del1 -> order stays PAID & device stays SOLD; returns to pending
        mockMvc.perform(post("/api/v1/logistics/deliveries/{id}/result", del1Id)
                        .header("Authorization", "Bearer " + tech1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"FAILED\",\"evidence_reference\":\"KH-VANG-NHA\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery_id").value(del1Id.toString()));

        mockMvc.perform(get("/api/v1/logistics/deliveries/{id}", del1Id)
                        .header("Authorization", "Bearer " + tech1Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.assignment_status").value("FAILED"));

        mockMvc.perform(get("/api/v1/logistics/pending-orders")
                        .header("Authorization", "Bearer " + dispatcherJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].order_id").value(order1Id.toString()))
                .andExpect(jsonPath("$.items[0].previous_delivery_status").value("FAILED"));

        assertEquals("PAID", jdbcTemplate.queryForObject(
                "SELECT status FROM sasms.sales_orders WHERE id = ?", String.class, order1Id));
        assertEquals("SOLD", jdbcTemplate.queryForObject(
                "SELECT status FROM sasms.devices WHERE id = ?", String.class, tvDeviceId));

        // Dispatcher schedules Delivery 2 (>= 30m after del1's end or clean future window)
        Instant start2 = end1.plus(45, ChronoUnit.MINUTES);
        Instant end2 = start2.plus(1, ChronoUnit.HOURS);
        MvcResult sched2Res = mockMvc.perform(post("/api/v1/logistics/deliveries")
                        .header("Authorization", "Bearer " + dispatcherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"order_id":"%s","technician_id":"%s","scheduled_start":"%s",
                                 "scheduled_end":"%s","address":"100 Nguyen Trai, Ha Noi"}
                                """.formatted(order1Id, ACTOR_TECH_1, start2, end2)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID del2Id = UUID.fromString(objectMapper.readTree(sched2Res.getResponse().getContentAsString())
                .get("delivery_id").asText());

        // Before del2 completes, schedule another order into 30m buffer conflict -> 409 SCHEDULE_CONFLICT
        // Create & pay non-install accessory order #3 first (via POS or ONLINE)
        MvcResult accOrderRes = mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                                 "items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_ACC_NO_INSTALL)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accOrderId = UUID.fromString(objectMapper.readTree(accOrderRes.getResponse().getContentAsString())
                .get("order_id").asText());
        MvcResult accInitRes = mockMvc.perform(post("/api/v1/online/assisted-orders/{id}/payments/sandbox/initiate", accOrderId)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"BANK_TRANSFER\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accPayId = UUID.fromString(objectMapper.readTree(accInitRes.getResponse().getContentAsString())
                .get("payment_id").asText());
        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", accOrderId, accPayId)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CAPTURED\"}"))
                .andExpect(status().isOk());

        // Attempt conflicting schedule inside 30-min buffer of del2 -> 409 SCHEDULE_CONFLICT
        Instant conflictStart = end2.plus(10, ChronoUnit.MINUTES);
        mockMvc.perform(post("/api/v1/logistics/deliveries")
                        .header("Authorization", "Bearer " + dispatcherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"order_id":"%s","technician_id":"%s","scheduled_start":"%s",
                                 "scheduled_end":"%s","address":"Conflict Test"}
                                """.formatted(accOrderId, ACTOR_TECH_1, conflictStart, conflictStart.plus(1, ChronoUnit.HOURS))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

        // Tech 1 completes Delivery 2 -> DELIVERED
        mockMvc.perform(post("/api/v1/logistics/deliveries/{id}/result", del2Id)
                        .header("Authorization", "Bearer " + tech1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"COMPLETED\",\"evidence_reference\":\"BB-OK-002\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery_id").value(del2Id.toString()));

        mockMvc.perform(get("/api/v1/logistics/deliveries/{id}", del2Id)
                        .header("Authorization", "Bearer " + tech1Jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.assignment_status").value("COMPLETED"));

        // 6. Reject the 24-month SKU and activate WAR-12 for the accessory.
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + cskhJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + tvDeviceId + "\"}"))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM sasms.warranties WHERE device_id = ?", Integer.class, tvDeviceId));

        UUID accDeviceId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT device_id::text FROM sasms.order_devices WHERE order_id = ? AND active LIMIT 1",
                String.class, accOrderId));
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + cskhJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + accDeviceId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warranty.activation_basis").value("PAID"));
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + managerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + accDeviceId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotent_existing").value(true));

        // 7. Run SmsOutboxWorker in MOCK mode using worker dataSource and inspect via API
        var isolated = IsolatedPostgres.configured(IsolatedPostgres.Target.PHASE5);
        var workerDs = isolated.runtimeDataSource();
        var fixtureJdbc = new JdbcTemplate(isolated.adminDataSource());
        JdbcTemplate workerJdbc = new JdbcTemplate(workerDs);
        var workerTxManager = new DataSourceTransactionManager(workerDs);
        var smsWorker = new SmsOutboxWorker(
                workerJdbc,
                req -> new SmsResult(SmsResult.Status.MOCK_ACCEPTED, "mock-" + req.eventId(), "SMS_MOCK_ONLY"),
                JsonMapper.builder().build(),
                workerTxManager);
        for (int i = 0; i < 6; i++) {
            smsWorker.poll();
        }

        // Verify SMS monitor API sees MOCK_ACCEPTED & masked phone ****789 (customer phone 0909123789)
        mockMvc.perform(get("/api/v1/notifications/sms")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + cskhJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sms_mode").value("MOCK"))
                .andExpect(jsonPath("$.items[0].masked_destination").value("****789"));

        // Simulate FAILED status with attempts=1 via admin connection and requeue cleanly
        UUID warrantyOutboxId = jdbcTemplate.queryForObject(
                "SELECT id FROM sasms.outbox_events WHERE event_type = 'WarrantyActivated' ORDER BY created_at DESC LIMIT 1",
                UUID.class);
        fixtureJdbc.update(
                "UPDATE sasms.outbox_events SET notification_status = 'FAILED', attempts = 1, notification_error_code = 'SMS_MOCK_FAIL' WHERE id = ?",
                warrantyOutboxId);
        // Dispatcher does not have warranty.manage -> 403 on WarrantyActivated requeue
        mockMvc.perform(post("/api/v1/notifications/sms/{id}/requeue", warrantyOutboxId)
                        .header("Authorization", "Bearer " + dispatcherJwt))
                .andExpect(status().isForbidden());
        // CSKH has warranty.manage -> 200 QUEUED
        mockMvc.perform(post("/api/v1/notifications/sms/{id}/requeue", warrantyOutboxId)
                        .header("Authorization", "Bearer " + cskhJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notification_status").value("QUEUED"));
        fixtureJdbc.update("UPDATE sasms.outbox_events SET notification_status = 'FAILED', attempts = 3 WHERE id = ?",
                warrantyOutboxId);
        mockMvc.perform(post("/api/v1/notifications/sms/{id}/requeue", warrantyOutboxId)
                        .header("Authorization", "Bearer " + cskhJwt))
                .andExpect(status().isUnprocessableEntity());
        assertEquals("FAILED", jdbcTemplate.queryForObject(
                "SELECT notification_status FROM sasms.outbox_events WHERE id = ?", String.class, warrantyOutboxId));

        // 8. POS Cash Sale regression check: ensure normal POS order without customer succeeds cleanly
        MvcResult posDraft = mockMvc.perform(post("/api/v1/pos/orders")
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s",
                                 "items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, PROD_ACC_NO_INSTALL)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode posDraftJson = objectMapper.readTree(posDraft.getResponse().getContentAsString());
        UUID posOrderId = UUID.fromString(posDraftJson.get("order_id").asText());
        UUID posItemId = UUID.fromString(posDraftJson.get("items").get(0).get("order_item_id").asText());
        var posSelect = post("/api/v1/pos/orders/{id}/items/{itemId}/devices", posOrderId, posItemId)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","serial":"P5-ACC-0002"}
                                """.formatted(STORE_A));
        UUID raceKey = UUID.randomUUID();
        var onlineSelect = post("/api/v1/online/assisted-orders")
                .header("Authorization", "Bearer " + cashierJwt)
                .header("Idempotency-Key", raceKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                         "items":[{"product_id":"%s","quantity":1}]}
                        """.formatted(STORE_A, WH_A, CUSTOMER_ID, PROD_ACC_NO_INSTALL));
        var race = new java.util.concurrent.CyclicBarrier(2);
        int posStatus;
        MvcResult onlineResult;
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var pos = executor.submit(() -> {
                race.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return mockMvc.perform(posSelect).andReturn().getResponse().getStatus();
            });
            var online = executor.submit(() -> {
                race.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return mockMvc.perform(onlineSelect).andReturn();
            });
            posStatus = pos.get(15, java.util.concurrent.TimeUnit.SECONDS);
            onlineResult = online.get(15, java.util.concurrent.TimeUnit.SECONDS);
        }
        int onlineStatus = onlineResult.getResponse().getStatus();
        assertTrue((posStatus == 200) ^ (onlineStatus == 201),
                "Exactly one request wins the last serial: POS " + posStatus + ", ONLINE " + onlineStatus);
        assertEquals(1, jdbcTemplate.queryForObject("""
                SELECT count(*) FROM sasms.order_devices WHERE active AND device_id = ?
                """, Integer.class, DEV_ACC_2));
        if (onlineStatus == 201) {
            UUID onlineId = UUID.fromString(objectMapper.readTree(onlineResult.getResponse().getContentAsString())
                    .get("order_id").asText());
            mockMvc.perform(post("/api/v1/orders/{id}/cancel", onlineId)
                    .header("Authorization", "Bearer " + cashierJwt)).andExpect(status().isOk());
            mockMvc.perform(posSelect).andExpect(status().isOk());
        } else {
            assertEquals(409, onlineStatus);
            assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM sasms.sales_orders WHERE idempotency_key = ?",
                    Integer.class, raceKey));
        }
        mockMvc.perform(post("/api/v1/pos/orders/{id}/reserve", posOrderId)
                        .header("Authorization", "Bearer " + cashierJwt))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/pos/orders/{id}/payments/cash", posOrderId)
                        .header("Authorization", "Bearer " + cashierJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":250000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        assertEquals(1, jdbcTemplate.queryForObject("""
                SELECT count(*) FROM sasms.inventory_movements WHERE device_id = ? AND kind = 'SALE'
                """, Integer.class, DEV_ACC_2));

        // Verify Order Management read & detail timeline on both POS and ONLINE orders
        mockMvc.perform(get("/api/v1/orders")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + managerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_count").value(onlineStatus == 201 ? 6 : 5));
        mockMvc.perform(get("/api/v1/orders/{id}", order1Id)
                        .header("Authorization", "Bearer " + managerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.channel").value("ONLINE"))
                .andExpect(jsonPath("$.deliveries[0].status").value("DELIVERED"));
        mockMvc.perform(get("/api/v1/orders/{id}", order1Id)
                        .header("Authorization", "Bearer " + dispatcherJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payments").isEmpty())
                .andExpect(jsonPath("$.invoice").doesNotExist())
                .andExpect(jsonPath("$.order.latest_payment_method").doesNotExist());
        mockMvc.perform(get("/api/v1/orders/{id}", order1Id)
                        .header("Authorization", "Bearer " + dispatcherBJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/customers")
                        .queryParam("store_id", STORE_B.toString())
                        .header("Authorization", "Bearer " + dispatcherBJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        // Missing customer on POS order blocks warranty activation cleanly -> 422
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + cskhJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + DEV_ACC_2 + "\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    private static String issueJwt(String subject) {
        Instant now = Instant.now();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject(subject)
                        .claim("aud", List.of(AUDIENCE))
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(600))
                        .build())).getTokenValue();
    }



    private static void seed(Connection conn) throws Exception {
        try (Statement st = conn.createStatement()) {
            st.execute("""
                    INSERT INTO sasms.stores(id, code, name, address, is_active) VALUES
                        ('55000000-0000-4000-8000-000000000101', 'P5-A', 'Store A', '100 Nguyen Trai', true),
                        ('55000000-0000-4000-8000-000000000102', 'P5-B', 'Store B', '200 Le Loi', true);
                    INSERT INTO sasms.warehouses(id, store_id, code, name) VALUES
                        ('55000000-0000-4000-8000-000000000201', '55000000-0000-4000-8000-000000000101', 'P5-WH-A', 'WH A'),
                        ('55000000-0000-4000-8000-000000000202', '55000000-0000-4000-8000-000000000102', 'P5-WH-B', 'WH B');
                    INSERT INTO sasms.brands(id, name) VALUES ('55000000-0000-4000-8000-000000000301', 'P5 Brand');
                    INSERT INTO sasms.categories(id, name) VALUES ('55000000-0000-4000-8000-000000000302', 'P5 Cat');
                    INSERT INTO sasms.products(id, sku, brand_id, category_id, name, specifications, list_price, warranty_months, is_active, requires_installation) VALUES
                        ('55000000-0000-4000-8000-000000000701', 'P5-TV-55', '55000000-0000-4000-8000-000000000301', '55000000-0000-4000-8000-000000000302', 'Smart TV 55', '{}'::jsonb, 12000000.00, 24, true, true),
                        ('55000000-0000-4000-8000-000000000702', 'P5-ACC-01', '55000000-0000-4000-8000-000000000301', '55000000-0000-4000-8000-000000000302', 'Accessory HDMI', '{}'::jsonb, 250000.00, 12, true, false),
                        ('55000000-0000-4000-8000-000000000703', 'P5-INACT', '55000000-0000-4000-8000-000000000301', '55000000-0000-4000-8000-000000000302', 'Inactive SKU', '{}'::jsonb, 100000.00, 12, false, true);
                    INSERT INTO sasms.customers(id, code, full_name, phone, address) VALUES
                        ('55000000-0000-4000-8000-000000000901', 'P5-CUS-1', 'Nguyen Thi Demo', '0909123789', '100 Nguyen Trai, Ha Noi');
                    INSERT INTO sasms.users(id, email, full_name, auth_subject, is_active) VALUES
                        ('55000000-0000-4000-8000-000000000001', 'p5-cashier@sasms.test', 'P5 Cashier', 'urn:sasms:p5-it:cashier', true),
                        ('55000000-0000-4000-8000-000000000002', 'p5-mgr@sasms.test', 'P5 Manager', 'urn:sasms:p5-it:manager', true),
                        ('55000000-0000-4000-8000-000000000003', 'p5-disp@sasms.test', 'P5 Dispatcher', 'urn:sasms:p5-it:dispatcher', true),
                        ('55000000-0000-4000-8000-000000000004', 'p5-tech1@sasms.test', 'P5 Tech 1', 'urn:sasms:p5-it:tech1', true),
                        ('55000000-0000-4000-8000-000000000005', 'p5-tech2@sasms.test', 'P5 Tech 2', 'urn:sasms:p5-it:tech2', true),
                        ('55000000-0000-4000-8000-000000000006', 'p5-cskh@sasms.test', 'P5 CSKH', 'urn:sasms:p5-it:cskh', true),
                        ('55000000-0000-4000-8000-000000000007', 'p5-disp-b@sasms.test', 'P5 Dispatcher B', 'urn:sasms:p5-it:dispatcher-b', true),
                        ('55000000-0000-4000-8000-000000000008', 'p5-wh@sasms.test', 'P5 Warehouse', 'urn:sasms:p5-it:wh', true);
                    INSERT INTO sasms.user_roles(user_id, role_code, store_id) VALUES
                        ('55000000-0000-4000-8000-000000000001', 'CASHIER', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000002', 'STORE_MANAGER', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000003', 'DISPATCHER', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000004', 'TECHNICIAN', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000005', 'TECHNICIAN', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000006', 'CUSTOMER_SERVICE', '55000000-0000-4000-8000-000000000101'),
                        ('55000000-0000-4000-8000-000000000007', 'DISPATCHER', '55000000-0000-4000-8000-000000000102'),
                        ('55000000-0000-4000-8000-000000000008', 'WAREHOUSE_STAFF', '55000000-0000-4000-8000-000000000101');
                    INSERT INTO sasms.sales_orders(code, store_id, warehouse_id, customer_id, channel, status, created_by)
                    VALUES ('P5-CUSTOMER-SCOPE', '55000000-0000-4000-8000-000000000101',
                            '55000000-0000-4000-8000-000000000201', '55000000-0000-4000-8000-000000000901',
                            'POS', 'DRAFT', '55000000-0000-4000-8000-000000000001');
                    INSERT INTO sasms.suppliers(id, code, name) VALUES ('55000000-0000-4000-8000-000000000401', 'P5-SUP', 'P5 Sup');
                    INSERT INTO sasms.purchase_orders(id, code, supplier_id, warehouse_id, status, created_by) VALUES
                        ('55000000-0000-4000-8000-000000000501', 'P5-PO-01', '55000000-0000-4000-8000-000000000401', '55000000-0000-4000-8000-000000000201', 'APPROVED', '55000000-0000-4000-8000-000000000008');
                    INSERT INTO sasms.purchase_order_items(id, purchase_order_id, product_id, quantity, unit_cost) VALUES
                        ('55000000-0000-4000-8000-000000000511', '55000000-0000-4000-8000-000000000501', '55000000-0000-4000-8000-000000000701', 10, 8000000.00),
                        ('55000000-0000-4000-8000-000000000512', '55000000-0000-4000-8000-000000000501', '55000000-0000-4000-8000-000000000702', 10, 100000.00);
                    INSERT INTO sasms.goods_receipts(id, code, purchase_order_id, warehouse_id, status, received_by) VALUES
                        ('55000000-0000-4000-8000-000000000601', 'P5-GR-01', '55000000-0000-4000-8000-000000000501', '55000000-0000-4000-8000-000000000201', 'OPEN', '55000000-0000-4000-8000-000000000008');
                    INSERT INTO sasms.goods_receipt_items(id, receipt_id, purchase_order_id, purchase_order_item_id, product_id, quantity) VALUES
                        ('55000000-0000-4000-8000-000000000611', '55000000-0000-4000-8000-000000000601', '55000000-0000-4000-8000-000000000501', '55000000-0000-4000-8000-000000000511', '55000000-0000-4000-8000-000000000701', 10),
                        ('55000000-0000-4000-8000-000000000612', '55000000-0000-4000-8000-000000000601', '55000000-0000-4000-8000-000000000501', '55000000-0000-4000-8000-000000000512', '55000000-0000-4000-8000-000000000702', 10);
                    INSERT INTO sasms.devices(id, product_id, receipt_item_id, warehouse_id, serial, status) VALUES
                        ('55000000-0000-4000-8000-000000000801', '55000000-0000-4000-8000-000000000701', '55000000-0000-4000-8000-000000000611', '55000000-0000-4000-8000-000000000201', 'P5-TV-0001', 'IN_STOCK'),
                        ('55000000-0000-4000-8000-000000000802', '55000000-0000-4000-8000-000000000701', '55000000-0000-4000-8000-000000000611', '55000000-0000-4000-8000-000000000201', 'P5-TV-0002', 'IN_STOCK'),
                        ('55000000-0000-4000-8000-000000000803', '55000000-0000-4000-8000-000000000702', '55000000-0000-4000-8000-000000000612', '55000000-0000-4000-8000-000000000201', 'P5-ACC-0001', 'IN_STOCK'),
                        ('55000000-0000-4000-8000-000000000804', '55000000-0000-4000-8000-000000000702', '55000000-0000-4000-8000-000000000612', '55000000-0000-4000-8000-000000000201', 'P5-ACC-0002', 'IN_STOCK');
                    """);
        }
    }
}
