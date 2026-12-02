package com.smartelectronicsupermarket.security.demo;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.security.config.SasmsJwtProperties;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Local coursework/demo only: fixed demo accounts, DB authorization remains authoritative. */
@RestController
@Profile("local-demo")
@RequestMapping("/api/v1/auth")
public class LocalDemoAuthController {
    private static final UUID STORE = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID WAREHOUSE = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final String SELECT = """
            SELECT u.id, u.auth_subject, u.full_name, u.email, ur.role_code
              FROM sasms.users u JOIN sasms.user_roles ur ON ur.user_id = u.id
             WHERE u.is_active AND u.auth_subject IS NOT NULL
               AND EXISTS (
                   SELECT 1 FROM sasms.stores s
                    JOIN sasms.warehouses w ON w.store_id = s.id
                    WHERE s.id = ? AND s.is_active AND w.id = ?
               )
               AND (
                   (ur.store_id = ? AND (
                       (u.email = 'cashier@example.invalid' AND ur.role_code = 'CASHIER')
                       OR (u.email = 'manager@example.invalid' AND ur.role_code = 'STORE_MANAGER')
                       OR (u.email = 'warehouse.staff@example.invalid' AND ur.role_code = 'WAREHOUSE_STAFF')
                       OR (u.email = 'dispatcher@example.invalid' AND ur.role_code = 'DISPATCHER')
                       OR (u.email = 'technician@example.invalid' AND ur.role_code = 'TECHNICIAN')
                       OR (u.email = 'cskh@example.invalid' AND ur.role_code = 'CUSTOMER_SERVICE')
                   ))
                   OR (ur.store_id IS NULL AND u.email = 'catalog.manager@example.invalid' AND ur.role_code = 'CATALOG_MANAGER')
               )
            """;

    private record AccountBinding(String email, String roleCode, boolean globalScope) {}

    private static final Map<String, AccountBinding> ACCOUNTS = Map.of(
            "cashier.demo", new AccountBinding("cashier@example.invalid", "CASHIER", false),
            "manager.demo", new AccountBinding("manager@example.invalid", "STORE_MANAGER", false),
            "warehouse.demo", new AccountBinding("warehouse.staff@example.invalid", "WAREHOUSE_STAFF", false),
            "catalog.demo", new AccountBinding("catalog.manager@example.invalid", "CATALOG_MANAGER", true),
            "dispatcher.demo", new AccountBinding("dispatcher@example.invalid", "DISPATCHER", false),
            "technician.demo", new AccountBinding("technician@example.invalid", "TECHNICIAN", false),
            "cskh.demo", new AccountBinding("cskh@example.invalid", "CUSTOMER_SERVICE", false));

    private final JdbcTemplate db;
    private final LocalDemoJwt jwt;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final Map<String, String> hashes;
    private final String dummyHash;
    private long windowStart = System.nanoTime();
    private int attempts;

    public LocalDemoAuthController(JdbcTemplate db, LocalDemoJwt jwt, SasmsJwtProperties props,
            String url, String dbUser, String address, int port,
            String cashierPassword, String managerPassword) {
        this(db, jwt, props, url, dbUser, address, port, cashierPassword, managerPassword, "", "", "", "", "");
    }

    public LocalDemoAuthController(JdbcTemplate db, LocalDemoJwt jwt, SasmsJwtProperties props,
            String url, String dbUser, String address, int port,
            String cashierPassword, String managerPassword,
            String warehousePassword, String catalogPassword) {
        this(db, jwt, props, url, dbUser, address, port,
                cashierPassword, managerPassword, warehousePassword, catalogPassword, "", "", "");
    }

    @Autowired
    public LocalDemoAuthController(JdbcTemplate db, LocalDemoJwt jwt, SasmsJwtProperties props,
            @Value("${spring.datasource.url:}") String url,
            @Value("${spring.datasource.username:}") String dbUser,
            @Value("${server.address:}") String address,
            @Value("${server.port:8080}") int port,
            @Value("${sasms.demo.cashier-password:}") String cashierPassword,
            @Value("${sasms.demo.manager-password:}") String managerPassword,
            @Value("${sasms.demo.warehouse-password:}") String warehousePassword,
            @Value("${sasms.demo.catalog-password:}") String catalogPassword,
            @Value("${sasms.demo.dispatcher-password:}") String dispatcherPassword,
            @Value("${sasms.demo.technician-password:}") String technicianPassword,
            @Value("${sasms.demo.cskh-password:}") String cskhPassword) {
        if (!"jdbc:postgresql://127.0.0.1:15435/sasms_demo".equals(url)
                || !"tv4_demo_app".equals(dbUser) || !"127.0.0.1".equals(address) || port != 8080
                || !LocalDemoJwt.ISSUER.equals(props.issuer()) || !LocalDemoJwt.AUDIENCE.equals(props.audience())
                || !LocalDemoJwt.JWKS.equals(props.jwksUri())) {
            throw new IllegalStateException("Local demo requires isolated DB, loopback and local issuer");
        }
        if (!validPassword(cashierPassword) || !validPassword(managerPassword)
                || cashierPassword.equals(managerPassword)) {
            throw new IllegalStateException("Set two distinct demo passwords, each 12-72 UTF-8 bytes");
        }
        Map<String, String> configuredRaw = new LinkedHashMap<>();
        configuredRaw.put("cashier.demo", cashierPassword);
        configuredRaw.put("manager.demo", managerPassword);
        registerOptionalPassword(configuredRaw, "warehouse.demo", warehousePassword);
        registerOptionalPassword(configuredRaw, "catalog.demo", catalogPassword);
        registerOptionalPassword(configuredRaw, "dispatcher.demo", dispatcherPassword);
        registerOptionalPassword(configuredRaw, "technician.demo", technicianPassword);
        registerOptionalPassword(configuredRaw, "cskh.demo", cskhPassword);

        Map<String, String> encodedHashes = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : configuredRaw.entrySet()) {
            encodedHashes.put(entry.getKey(), encoder.encode(entry.getValue()));
        }
        this.db = db;
        this.jwt = jwt;
        this.hashes = Map.copyOf(encodedHashes);
        dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    private static void registerOptionalPassword(Map<String, String> configuredRaw, String username, String password) {
        if (password == null || password.isEmpty()) {
            return;
        }
        if (!validPassword(password) || configuredRaw.containsValue(password)) {
            throw new IllegalStateException("Optional demo password must be distinct and 12-72 UTF-8 bytes");
        }
        configuredRaw.put(username, password);
    }

    private static boolean validPassword(String s) {
        if (s == null || s.length() > 72) return false;
        int size = s.getBytes(StandardCharsets.UTF_8).length;
        return size >= 12 && size <= 72;
    }

    // Local demo limiter. Global, bounded, no unbounded user-key cache.
    private synchronized boolean allowAttempt() {
        long now = System.nanoTime();
        if (now - windowStart >= 60_000_000_000L) {
            windowStart = now;
            attempts = 0;
        }
        return ++attempts <= 12;
    }

    public record Login(String username, String password) {
        @Override
        public String toString() {
            return "Login[username=" + username + ", password=[REDACTED]]";
        }
    }

    public record Session(String accessToken, long expiresIn, UUID actorId, String name, String role,
                          UUID storeId, UUID warehouseId) {
        @Override
        public String toString() {
            return "Session[accessToken=[REDACTED], expiresIn=" + expiresIn + ", actorId=" + actorId
                    + ", name=" + name + ", role=" + role + ", storeId=" + storeId
                    + ", warehouseId=" + warehouseId + "]";
        }
    }
    public record Me(UUID actorId, String name, String role, UUID storeId, UUID warehouseId) {}
    private record Actor(UUID id, String subject, String name, String role) {}

    private List<Actor> find(String predicate, Object... args) {
        Object[] params = new Object[3 + args.length];
        params[0] = STORE;
        params[1] = WAREHOUSE;
        params[2] = STORE;
        System.arraycopy(args, 0, params, 3, args.length);
        return db.query(SELECT + predicate,
                (rs, n) -> new Actor(rs.getObject("id", UUID.class), rs.getString("auth_subject"),
                        rs.getString("full_name"), rs.getString("role_code")), params);
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> authError(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getStatusCode().value() == 429 ? "Try again later" : "Invalid credentials"));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Session> login(@RequestBody Login request) {
        if (!allowAttempt()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try again later");
        if (request == null || request.username() == null || request.username().length() > 100
                || !validPassword(request.password())) throw denied();
        String name = request.username().strip().toLowerCase(java.util.Locale.ROOT);
        String hash = hashes.get(name);
        AccountBinding binding = ACCOUNTS.get(name);
        boolean matched = encoder.matches(request.password(), hash == null ? dummyHash : hash);
        if (!matched || hash == null || binding == null) throw denied();
        List<Actor> actors = find(" AND u.email = ? AND ur.role_code = ?", binding.email(), binding.roleCode());
        if (actors.size() != 1) throw denied();
        Actor actor = actors.getFirst();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Session(
                jwt.issue(actor.subject()), LocalDemoJwt.TTL_SECONDS, actor.id(), actor.name(), actor.role(), STORE, WAREHOUSE));
    }

    @GetMapping("/me")
    public ResponseEntity<Me> me(Authentication authentication) {
        List<Actor> actors = find(" AND u.id = ?", TrustedActorAccess.actorId(authentication));
        if (actors.size() != 1) throw denied();
        Actor actor = actors.getFirst();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Me(actor.id(), actor.name(), actor.role(), STORE, WAREHOUSE));
    }

    @GetMapping("/jwks")
    public ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jwt.publicJwks());
    }
}
