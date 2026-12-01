package com.smartelectronicsupermarket.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.smartelectronicsupermarket.logistics.data.DeliveryRecord;
import com.smartelectronicsupermarket.logistics.data.LogisticsDataAccess;
import com.smartelectronicsupermarket.logistics.data.LogisticsDispatchDataAccess;
import com.smartelectronicsupermarket.logistics.data.LogisticsDispatchDataAccess.DeliveryAccessContext;
import com.smartelectronicsupermarket.logistics.dto.DeliverySummaryResponse;
import com.smartelectronicsupermarket.logistics.dto.PendingDeliveryOrderResponse;
import com.smartelectronicsupermarket.logistics.dto.TechnicianOptionResponse;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.CatalogProductInfo;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.CustomerIdentity;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.OnlineOrderHeader;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.PaymentRecord;
import com.smartelectronicsupermarket.order.data.OrderManagementDataAccess;
import com.smartelectronicsupermarket.order.dto.CustomerLookupResponse;
import com.smartelectronicsupermarket.order.dto.OrderSummaryResponse;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.security.config.SasmsJwtDecoderFactory;
import com.smartelectronicsupermarket.security.config.SasmsJwtProperties;
import com.smartelectronicsupermarket.security.identity.ActorIdentityResolver;
import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.ExternalIdentity;
import com.smartelectronicsupermarket.sms.SmsMonitorDataAccess;
import com.smartelectronicsupermarket.sms.SmsMonitorDataAccess.SmsEventContext;
import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsOutboxItemResponse;
import com.smartelectronicsupermarket.warranty.data.WarrantyDataAccess;
import com.smartelectronicsupermarket.warranty.data.WarrantyDataAccess.DeviceWarrantyScope;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyEligibilityResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyRecordResponse;
import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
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

@org.springframework.test.context.ActiveProfiles("phase5-sandbox-test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "sasms.jwt.issuer=https://issuer.phase5.test",
        "sasms.jwt.audience=sasms-api",
        "sasms.jwt.jwks-uri=https://issuer.phase5.test/.well-known/jwks.json",
        "sasms.features.order-management-api.enabled=true",
        "sasms.features.online-order-api.enabled=true",
        "sasms.features.online-payment-sandbox.enabled=true",
        "sasms.features.logistics-api.enabled=true",
        "sasms.features.warranty-api.enabled=true",
        "sasms.features.sms-outbox-api.enabled=true",
        "sasms.sms.mode=MOCK"
})
@Import({Phase5RbacMatrixSecurityTest.TestSecurityBeans.class,
        com.smartelectronicsupermarket.online.controller.SandboxPaymentTestConfiguration.class})
class Phase5RbacMatrixSecurityTest {

    private static final String ISSUER = "https://issuer.phase5.test";
    private static final String AUDIENCE = "sasms-api";

    private static final UUID STORE_A = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID STORE_B = UUID.fromString("00000000-0000-4000-8000-000000000099");
    private static final UUID WH_A = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID CUSTOMER_ID = UUID.fromString("00000000-0000-4000-8000-000000000501");
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-4000-8000-000000000030");
    private static final UUID DEVICE_ID = UUID.fromString("00000000-0000-4000-8000-000000000040");
    private static final UUID ORDER_ID = UUID.fromString("00000000-0000-4000-8000-000000000070");
    private static final UUID PAYMENT_ID = UUID.fromString("00000000-0000-4000-8000-000000000080");
    private static final UUID DELIVERY_ID = UUID.fromString("00000000-0000-4000-8000-000000000090");
    private static final UUID WARRANTY_ID = UUID.fromString("00000000-0000-4000-8000-000000000100");
    private static final UUID SMS_EVENT_ID = UUID.fromString("00000000-0000-4000-8000-000000000110");

    private static final UUID ACTOR_CASHIER = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ACTOR_MANAGER = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID ACTOR_DISPATCHER = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID ACTOR_TECH_1 = UUID.fromString("10000000-0000-4000-8000-000000000004");
    private static final UUID ACTOR_TECH_2 = UUID.fromString("10000000-0000-4000-8000-000000000005");
    private static final UUID ACTOR_CSKH = UUID.fromString("10000000-0000-4000-8000-000000000006");
    private static final UUID ACTOR_CATALOG = UUID.fromString("10000000-0000-4000-8000-000000000007");

    private static final Map<UUID, Set<String>> STORE_A_PERMS = Map.of(
            ACTOR_CATALOG, Set.of("catalog.read", "catalog.write"),
            ACTOR_CASHIER, Set.of("catalog.read", "inventory.read", "sales.read", "sales.checkout", "payments.read", "ai.use"),
            ACTOR_MANAGER, Set.of("catalog.read", "inventory.read", "sales.read", "sales.approve", "payments.read", "warranty.manage", "reports.read"),
            ACTOR_DISPATCHER, Set.of("catalog.read", "inventory.read", "sales.read", "logistics.manage"),
            ACTOR_TECH_1, Set.of("catalog.read", "inventory.read", "sales.read", "logistics.execute", "warranty.manage"),
            ACTOR_TECH_2, Set.of("catalog.read", "inventory.read", "sales.read", "logistics.execute", "warranty.manage"),
            ACTOR_CSKH, Set.of("catalog.read", "inventory.read", "sales.read", "payments.read", "warranty.manage", "ai.use"));

    private static final RSAPublicKey PUBLIC_KEY;
    private static final JwtEncoder ENCODER;
    private static final JwtDecoder DECODER;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair kp = generator.generateKeyPair();
            PUBLIC_KEY = (RSAPublicKey) kp.getPublic();
            ENCODER = NimbusJwtEncoder.withKeyPair(PUBLIC_KEY, (RSAPrivateKey) kp.getPrivate()).build();
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(PUBLIC_KEY)
                    .signatureAlgorithm(SignatureAlgorithm.RS256)
                    .build();
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    new JwtTimestampValidator(),
                    new JwtIssuerValidator(ISSUER),
                    new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(AUDIENCE))));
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
    private OrderManagementDataAccess orderDataAccess;
    @MockitoBean
    private OnlineAssistedOrderDataAccess onlineDataAccess;
    @MockitoBean
    private LogisticsDataAccess logisticsDataAccess;
    @MockitoBean
    private LogisticsDispatchDataAccess logisticsDispatchDataAccess;
    @MockitoBean
    private WarrantyDataAccess warrantyDataAccess;
    @MockitoBean
    private SmsMonitorDataAccess smsMonitorDataAccess;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(applicationContext)
                .apply(springSecurity())
                .build();

        bindActor("sub-cashier", ACTOR_CASHIER);
        bindActor("sub-manager", ACTOR_MANAGER);
        bindActor("sub-dispatcher", ACTOR_DISPATCHER);
        bindActor("sub-tech-1", ACTOR_TECH_1);
        bindActor("sub-tech-2", ACTOR_TECH_2);
        bindActor("sub-cskh", ACTOR_CSKH);
        bindActor("sub-catalog", ACTOR_CATALOG);

        when(permissionChecker.hasPermission(any(), any(), any())).thenAnswer(inv -> {
            UUID actor = inv.getArgument(0);
            String perm = inv.getArgument(1);
            UUID store = inv.getArgument(2);
            if (actor == null || perm == null) return false;
            if (ACTOR_CATALOG.equals(actor)) {
                return STORE_A_PERMS.get(ACTOR_CATALOG).contains(perm);
            }
            if (!STORE_A.equals(store)) return false;
            return STORE_A_PERMS.getOrDefault(actor, Set.of()).contains(perm);
        });

        when(orderDataAccess.hasAnyStoreSalesRead(any())).thenAnswer(inv -> {
            UUID a = inv.getArgument(0);
            return !ACTOR_CATALOG.equals(a);
        });
        when(orderDataAccess.findOrderStoreId(ORDER_ID)).thenReturn(Optional.of(STORE_A));
        when(orderDataAccess.findOrderSummary(ORDER_ID)).thenReturn(Optional.of(new OrderSummaryResponse(
                ORDER_ID, "ONL-DEMO", STORE_A, "DEMO-HN", WH_A, "WH-HN",
                CUSTOMER_ID, "CUS-01", "Nguyen Van A", "****678", "ONLINE", "RESERVED",
                new BigDecimal("12000000"), Instant.now(), Instant.now().plusSeconds(1800),
                null, "PENDING", "BANK_TRANSFER", null, true)));
        when(orderDataAccess.findCustomers(any(), any(), any(), anyInt())).thenReturn(List.of(
                new CustomerLookupResponse(CUSTOMER_ID, "CUS-01", "Nguyen Van A", "****678", "Ha Noi")));
        when(orderDataAccess.listOrders(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());

        when(onlineDataAccess.findOrderById(ORDER_ID)).thenReturn(Optional.of(new OnlineOrderHeader(
                ORDER_ID, "ONL-DEMO", UUID.randomUUID(), STORE_A, WH_A, CUSTOMER_ID, "Nguyen Van A", "0901234678",
                "ONLINE", "RESERVED", new BigDecimal("12000000"), ACTOR_CASHIER, Instant.now().plusSeconds(1800), Instant.now())));
        when(onlineDataAccess.isWarehouseInActiveStore(WH_A, STORE_A)).thenReturn(true);
        when(onlineDataAccess.findCustomer(CUSTOMER_ID, STORE_A)).thenReturn(Optional.of(new CustomerIdentity(CUSTOMER_ID, "Nguyen Van A", "0901234678")));
        when(onlineDataAccess.findProduct(PRODUCT_ID)).thenReturn(Optional.of(new CatalogProductInfo(PRODUCT_ID, "TV-55", "Smart TV", new BigDecimal("12000000"), true)));
        when(onlineDataAccess.findPaymentById(ORDER_ID, PAYMENT_ID)).thenReturn(Optional.of(new PaymentRecord(
                PAYMENT_ID, ORDER_ID, "BANK_TRANSFER", "CAPTURED", new BigDecimal("12000000"),
                "SANDBOX-00000000", Instant.now(), Instant.now())));
        when(onlineDataAccess.findInvoiceNumber(ORDER_ID)).thenReturn(Optional.of("RECEIPT-ONL-DEMO"));

        when(logisticsDispatchDataAccess.hasAnyStorePermission(any(), any())).thenAnswer(inv -> {
            UUID a = inv.getArgument(0);
            String p = inv.getArgument(1);
            return STORE_A_PERMS.getOrDefault(a, Set.of()).contains(p);
        });
        when(logisticsDispatchDataAccess.findPendingOrders(any(), any(), anyInt(), anyInt())).thenReturn(List.of(
                new PendingDeliveryOrderResponse(ORDER_ID, "ONL-DEMO", STORE_A, "ONLINE",
                        new BigDecimal("12000000"), Instant.now(), CUSTOMER_ID, "Nguyen Van A",
                        "****678", "Ha Noi", true, 1, null)));
        when(logisticsDispatchDataAccess.findTechnicians(any(), any())).thenReturn(List.of(
                new TechnicianOptionResponse(ACTOR_TECH_1, "Ky Thuat 1", STORE_A, true, 0)));
        when(logisticsDispatchDataAccess.findDeliveryAccessContext(DELIVERY_ID))
                .thenReturn(Optional.of(new DeliveryAccessContext(STORE_A, ACTOR_TECH_1)));
        when(logisticsDispatchDataAccess.findDeliverySummary(DELIVERY_ID)).thenReturn(Optional.of(
                new DeliverySummaryResponse(DELIVERY_ID, ORDER_ID, "ONL-DEMO", STORE_A, "ONLINE",
                        "Nguyen Van A", "****678", "Ha Noi", Instant.now().plusSeconds(3600),
                        Instant.now().plusSeconds(7200), null, "ASSIGNED", ACTOR_TECH_1, "Ky Thuat 1", "ASSIGNED", null, 1)));
        when(logisticsDispatchDataAccess.findDeliveryDevices(DELIVERY_ID)).thenReturn(List.of());
        when(logisticsDispatchDataAccess.findDeliveryTimeline(DELIVERY_ID)).thenReturn(List.of());

        when(warrantyDataAccess.hasAnyStoreWarrantyManage(any())).thenAnswer(inv ->
                STORE_A_PERMS.getOrDefault(inv.getArgument(0), Set.of()).contains("warranty.manage"));
        when(warrantyDataAccess.findDeviceScope(DEVICE_ID))
                .thenReturn(Optional.of(new DeviceWarrantyScope(DEVICE_ID, ORDER_ID, STORE_A)));
        when(warrantyDataAccess.listWarranties(any(), any(), any(), anyInt())).thenReturn(List.of(
                new WarrantyRecordResponse(WARRANTY_ID, DEVICE_ID, "***-0001", "TV-55", "Smart TV", 24,
                        "WAR-12", 12, CUSTOMER_ID, "Nguyen Van A", "****678",
                        LocalDate.of(2026, 11, 29), LocalDate.of(2027, 11, 29), "ACTIVE",
                        "INSTALLATION_COMPLETED", Instant.now(), ORDER_ID, "ONL-DEMO", STORE_A, "MOCK_ACCEPTED", "note")));
        when(warrantyDataAccess.listSoldDevices(any(), any(), any(), anyInt())).thenReturn(List.of(
                new WarrantyEligibilityResponse(DEVICE_ID, "***-0001", PRODUCT_ID, "TV-55", "Smart TV", 24,
                        STORE_A, ORDER_ID, "ONL-DEMO", Instant.now(), "PAID", "ONLINE",
                        null, null, true, null, null, null, null, null,
                        false, List.of("MISSING_CUSTOMER_IDENTITY", "INSTALLATION_NOT_COMPLETED"), "note")));
        when(warrantyDataAccess.listClaims(any(), any(), anyInt())).thenReturn(List.of());
        when(warrantyDataAccess.listPolicies()).thenReturn(List.of());

        when(smsMonitorDataAccess.hasAnySmsViewPermission(any())).thenAnswer(inv -> {
            Set<String> perms = STORE_A_PERMS.getOrDefault(inv.getArgument(0), Set.of());
            return perms.contains("warranty.manage") || perms.contains("logistics.manage");
        });
        when(smsMonitorDataAccess.findSmsEventContext(SMS_EVENT_ID)).thenReturn(Optional.of(
                new SmsEventContext(SMS_EVENT_ID, "WarrantyActivated", STORE_A, "warranty.manage")));
        when(smsMonitorDataAccess.listSmsEvents(any(), any(), any(), anyInt())).thenReturn(List.of(
                new SmsOutboxItemResponse(SMS_EVENT_ID, "warranty", WARRANTY_ID, "WarrantyActivated",
                        "MOCK_ACCEPTED", 1, 3, "****678", "mock-1", "SMS_MOCK_ONLY", STORE_A, ORDER_ID, "ONL-DEMO",
                        Instant.now(), null, false)));
    }

    @Test
    void orderAndOnlineEndpointsEnforceRbacIdempotencyAndSandboxGuards() throws Exception {
        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/orders")
                        .queryParam("store_id", STORE_B.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cashier")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/customers")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-catalog")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/customers")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cashier")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].masked_phone").value("****678"));

        // Non-cashier cannot create assisted online orders or initiate sandbox payment
        mockMvc.perform(post("/api/v1/online/assisted-orders")
                        .header("Authorization", "Bearer " + jwt("sub-cskh"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"store_id":"%s","warehouse_id":"%s","customer_id":"%s",
                                 "items":[{"product_id":"%s","quantity":1}]}
                                """.formatted(STORE_A, WH_A, CUSTOMER_ID, PRODUCT_ID)))
                .andExpect(status().isForbidden());

        // Reject CASH in online payment initiate -> 422
        mockMvc.perform(post("/api/v1/online/assisted-orders/{id}/payments/sandbox/initiate", ORDER_ID)
                        .header("Authorization", "Bearer " + jwt("sub-cashier"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"CASH\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.field").value("method"));

        // Tampered expected_amount rejected -> 422
        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", ORDER_ID, PAYMENT_ID)
                        .header("Authorization", "Bearer " + jwt("sub-cashier"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CAPTURED\",\"expected_amount\":1000}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.field").value("expected_amount"));

        // Duplicate CAPTURED callback returns idempotent replay cleanly with disclaimer
        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", ORDER_ID, PAYMENT_ID)
                        .header("Authorization", "Bearer " + jwt("sub-cashier"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CAPTURED\",\"provider_reference\":\"SANDBOX-00000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotent_replay").value(true))
                .andExpect(jsonPath("$.simulated").value(true));

        // Conflicting FAILED callback against already CAPTURED -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/online/assisted-orders/{o}/payments/{p}/sandbox/callback", ORDER_ID, PAYMENT_ID)
                        .header("Authorization", "Bearer " + jwt("sub-cashier"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"FAILED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void logisticsWarrantyAndSmsEndpointsEnforceRoleAndScopeBoundaries() throws Exception {
        // Dispatcher reads pending & technicians
        mockMvc.perform(get("/api/v1/logistics/pending-orders")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-dispatcher")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].order_code").value("ONL-DEMO"));

        // Technician denied pending-orders (logistics.manage required), allowed own delivery detail
        mockMvc.perform(get("/api/v1/logistics/pending-orders")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-tech-1")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/logistics/deliveries/{id}/detail", DELIVERY_ID)
                        .header("Authorization", "Bearer " + jwt("sub-tech-1")))
                .andExpect(status().isOk());

        // Different technician cannot inspect another technician's assignment
        mockMvc.perform(get("/api/v1/logistics/deliveries/{id}/detail", DELIVERY_ID)
                        .header("Authorization", "Bearer " + jwt("sub-tech-2")))
                .andExpect(status().isForbidden());

        // Cashier denied warranty endpoint; CSKH allowed
        mockMvc.perform(get("/api/v1/warranties")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cashier")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/warranties")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cskh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sold_devices[0].blockers[0]").value("MISSING_CUSTOMER_IDENTITY"));

        // Warranty activation constraint failure maps cleanly to 422 without leaking SQL
        when(warrantyDataAccess.activateWarranty(DEVICE_ID, ACTOR_CSKH))
                .thenThrow(new DataIntegrityViolationException("db error", new SQLException("sql detail leak", "23514")));
        mockMvc.perform(post("/api/v1/warranties/activate")
                        .header("Authorization", "Bearer " + jwt("sub-cskh"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"" + DEVICE_ID + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.field").value("device_id"));

        // SMS monitor masks destination & discloses MOCK mode; Cashier denied
        mockMvc.perform(get("/api/v1/notifications/sms")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cashier")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/notifications/sms")
                        .queryParam("store_id", STORE_A.toString())
                        .header("Authorization", "Bearer " + jwt("sub-cskh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sms_mode").value("MOCK"))
                .andExpect(jsonPath("$.provider_configured").value(false))
                .andExpect(jsonPath("$.items[0].masked_destination").value("****678"));
    }

    private void bindActor(String subject, UUID actorId) {
        when(actorIdentityResolver.resolve(new ExternalIdentity(ISSUER, subject)))
                .thenReturn(Optional.of(new AuthenticatedActor(actorId)));
    }

    private static String jwt(String subject) {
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
