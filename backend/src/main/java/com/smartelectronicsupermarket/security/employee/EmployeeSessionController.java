package com.smartelectronicsupermarket.security.employee;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgresql & !local-demo")
@ConditionalOnProperty(name = "sasms.security.employee-session.enabled", havingValue = "true")
public class EmployeeSessionController {
    static final String SCOPES = """
            SELECT u.full_name, r.code AS role, s.id AS store_id, s.code AS store_code,
                   w.id AS warehouse_id, w.code AS warehouse_code,
                   ARRAY(SELECT rp.permission_code FROM sasms.role_permissions rp
                         WHERE rp.role_code = r.code ORDER BY rp.permission_code) AS permissions
            FROM sasms.users u
            JOIN sasms.user_roles ur ON ur.user_id = u.id
            JOIN sasms.roles r ON r.code = ur.role_code AND NOT r.is_legacy
            LEFT JOIN sasms.stores s ON s.id = ur.store_id AND s.is_active
            LEFT JOIN sasms.warehouses w ON w.store_id = s.id
            WHERE u.id = ? AND u.is_active AND (ur.store_id IS NULL OR s.id IS NOT NULL)
            ORDER BY r.code, s.code, w.code
            """;

    private final JdbcTemplate jdbc;

    public EmployeeSessionController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/auth/employee-session")
    public ResponseEntity<Session> session(Authentication authentication) {
        UUID actorId = TrustedActorAccess.actorId(authentication);
        var rows = jdbc.query(SCOPES, (rs, index) -> {
            var values = rs.getArray("permissions");
            try {
                return new Assignment(rs.getString("full_name"), new Scope(
                        rs.getString("role"), rs.getObject("store_id", UUID.class), rs.getString("store_code"),
                        rs.getObject("warehouse_id", UUID.class), rs.getString("warehouse_code"),
                        Arrays.asList((String[]) values.getArray())));
            } finally {
                values.free();
            }
        }, actorId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("No active employee assignment");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Session(actorId, rows.getFirst().name(), rows.stream().map(Assignment::scope).toList()));
    }

    private record Assignment(String name, Scope scope) {}

    public record Scope(String role, UUID storeId, String storeCode, UUID warehouseId,
                        String warehouseCode, List<String> permissions) {}

    public record Session(UUID actorId, String name, List<Scope> scopes) {}
}
