package com.smartelectronicsupermarket.security.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartelectronicsupermarket.security.config.SasmsJwtProperties;
import com.smartelectronicsupermarket.security.demo.LocalDemoAuthController.Login;
import com.smartelectronicsupermarket.security.demo.LocalDemoAuthController.Session;
import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class LocalDemoAuthControllerTest {

    private static final String URL = "jdbc:postgresql://127.0.0.1:15435/sasms_demo";
    private static final String USER = "tv4_demo_app";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 8080;

    private JdbcTemplate db;
    private LocalDemoJwt jwt;
    private SasmsJwtProperties props;

    @BeforeEach
    void setUp() {
        db = mock(JdbcTemplate.class);
        jwt = new LocalDemoJwt();
        props = new SasmsJwtProperties(LocalDemoJwt.ISSUER, LocalDemoJwt.AUDIENCE, LocalDemoJwt.JWKS);
    }

    @Test
    void worksWithDefaultCashierAndManagerWhenOptionalRolePasswordsAreBlank() {
        LocalDemoAuthController controller = new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234", "", "");

        assertNotNull(controller);
        assertThrows(ResponseStatusException.class,
                () -> controller.login(new Login("warehouse.demo", "WarehousePass#1234")));
    }

    @Test
    void rejectsOptionalPasswordThatIsTooShortOrMatchesAnotherDemoAccount() {
        assertThrows(IllegalStateException.class, () -> new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234", "short", ""));

        assertThrows(IllegalStateException.class, () -> new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234", "CashierPass#1234", ""));
    }

    @Test
    void optionalWarehouseAndCatalogDemoAccountsAuthenticateWhenConfiguredAndActiveInDb() throws Exception {
        LocalDemoAuthController controller = new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234",
                "WarehousePass#1234", "CatalogPass#1234");

        UUID whUser = UUID.fromString("00000000-0000-4000-8000-000000000903");
        UUID catUser = UUID.fromString("00000000-0000-4000-8000-000000000902");

        when(db.query(anyString(), any(RowMapper.class), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    String email = invocation.getArgument(5);
                    String role = invocation.getArgument(6);
                    if ("warehouse.staff@example.invalid".equals(email) && "WAREHOUSE_STAFF".equals(role)) {
                        return List.of(newActor(whUser, "wh-sub", "Demo Warehouse", "WAREHOUSE_STAFF"));
                    }
                    if ("catalog.manager@example.invalid".equals(email) && "CATALOG_MANAGER".equals(role)) {
                        return List.of(newActor(catUser, "cat-sub", "Demo Catalog", "CATALOG_MANAGER"));
                    }
                    return List.of();
                });

        ResponseEntity<Session> whLogin = controller.login(new Login("warehouse.demo", "WarehousePass#1234"));
        assertEquals(200, whLogin.getStatusCode().value());
        assertEquals("WAREHOUSE_STAFF", whLogin.getBody().role());
        assertEquals(whUser, whLogin.getBody().actorId());

        ResponseEntity<Session> catLogin = controller.login(new Login("catalog.demo", "CatalogPass#1234"));
        assertEquals(200, catLogin.getStatusCode().value());
        assertEquals("CATALOG_MANAGER", catLogin.getBody().role());
        assertEquals(catUser, catLogin.getBody().actorId());

        assertThrows(ResponseStatusException.class,
                () -> controller.login(new Login("warehouse.fixture", "WarehousePass#1234")));

        Field selectField = LocalDemoAuthController.class.getDeclaredField("SELECT");
        selectField.setAccessible(true);
        String sql = ((String) selectField.get(null)).replaceAll("\\s+", " ").toLowerCase();
        assertTrue(sql.contains("u.email = 'warehouse.staff@example.invalid' and ur.role_code = 'warehouse_staff'"));
        assertTrue(sql.contains("ur.store_id is null and u.email = 'catalog.manager@example.invalid'"));
        assertFalse(sql.contains("warehouse.fixture@example.invalid"));
    }

    @Test
    void phase5DispatcherTechnicianAndCskhDemoAccountsAuthenticateWhenConfigured() {
        LocalDemoAuthController controller = new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234",
                "", "",
                "DispatchPass#1234", "TechnicianPass#12", "CskhDemoPass#1234");

        UUID dispUser = UUID.fromString("00000000-0000-4000-8000-000000000904");
        UUID techUser = UUID.fromString("00000000-0000-4000-8000-000000000905");
        UUID cskhUser = UUID.fromString("00000000-0000-4000-8000-000000000906");

        when(db.query(anyString(), any(RowMapper.class), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    String email = invocation.getArgument(5);
                    String role = invocation.getArgument(6);
                    if ("dispatcher@example.invalid".equals(email) && "DISPATCHER".equals(role)) {
                        return List.of(newActor(dispUser, "disp-sub", "Demo Dispatcher", "DISPATCHER"));
                    }
                    if ("technician@example.invalid".equals(email) && "TECHNICIAN".equals(role)) {
                        return List.of(newActor(techUser, "tech-sub", "Demo Technician", "TECHNICIAN"));
                    }
                    if ("cskh@example.invalid".equals(email) && "CUSTOMER_SERVICE".equals(role)) {
                        return List.of(newActor(cskhUser, "cskh-sub", "Demo CSKH", "CUSTOMER_SERVICE"));
                    }
                    return List.of();
                });

        ResponseEntity<Session> dispLogin = controller.login(new Login("dispatcher.demo", "DispatchPass#1234"));
        assertEquals(200, dispLogin.getStatusCode().value());
        assertEquals("DISPATCHER", dispLogin.getBody().role());

        ResponseEntity<Session> techLogin = controller.login(new Login("technician.demo", "TechnicianPass#12"));
        assertEquals(200, techLogin.getStatusCode().value());
        assertEquals("TECHNICIAN", techLogin.getBody().role());

        ResponseEntity<Session> cskhLogin = controller.login(new Login("cskh.demo", "CskhDemoPass#1234"));
        assertEquals(200, cskhLogin.getStatusCode().value());
        assertEquals("CUSTOMER_SERVICE", cskhLogin.getBody().role());

        // Disabled when optional Phase 5 passwords are blank
        LocalDemoAuthController defaultController = new LocalDemoAuthController(
                db, jwt, props, URL, USER, HOST, PORT,
                "CashierPass#1234", "ManagerPass#1234");
        assertThrows(ResponseStatusException.class,
                () -> defaultController.login(new Login("dispatcher.demo", "DispatchPass#1234")));
    }

    @Test
    void loginAndSessionToStringRedactPasswordsAndJwtTokens() {
        Login login = new Login("cashier.demo", "SensitivePass#9999");
        assertFalse(login.toString().contains("SensitivePass#9999"));
        assertTrue(login.toString().contains("password=[REDACTED]"));
        assertTrue(login.toString().contains("cashier.demo"));

        Session session = new Session(
                "eyJhbGciOiJSUzI1NiJ9.eyJzZWNyZXQiOnRydWV9.signature",
                600,
                UUID.fromString("00000000-0000-4000-8000-000000000903"),
                "Demo Warehouse",
                "WAREHOUSE_STAFF",
                UUID.fromString("00000000-0000-4000-8000-000000000010"),
                UUID.fromString("00000000-0000-4000-8000-000000000011"));
        assertFalse(session.toString().contains("eyJhbGciOiJSUzI1NiJ9"));
        assertTrue(session.toString().contains("accessToken=[REDACTED]"));
    }

    private static Object newActor(UUID id, String sub, String name, String role) throws Exception {
        Class<?> actorClass = Class.forName(
                "com.smartelectronicsupermarket.security.demo.LocalDemoAuthController$Actor");
        var ctor = actorClass.getDeclaredConstructor(UUID.class, String.class, String.class, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(id, sub, name, role);
    }
}
