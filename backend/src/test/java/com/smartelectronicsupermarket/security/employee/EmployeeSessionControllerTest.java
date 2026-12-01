package com.smartelectronicsupermarket.security.employee;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.Array;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.security.identity.AuthenticatedActor;
import com.smartelectronicsupermarket.security.identity.TrustedActorAuthenticationToken;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

class EmployeeSessionControllerTest {
    private static final UUID ACTOR = UUID.randomUUID();

    @Test
    void trustedActorGetsOnlyDatabaseAssignmentsAndNoStoreCache() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var rs = mock(ResultSet.class);
        var permissions = mock(Array.class);
        var store = UUID.randomUUID();
        var warehouse = UUID.randomUUID();
        when(rs.getString("full_name")).thenReturn("Synthetic employee");
        when(rs.getString("role")).thenReturn("WAREHOUSE_STAFF");
        when(rs.getObject("store_id", UUID.class)).thenReturn(store);
        when(rs.getObject("warehouse_id", UUID.class)).thenReturn(warehouse);
        when(rs.getArray("permissions")).thenReturn(permissions);
        when(permissions.getArray()).thenReturn(new String[]{"inventory.receive"});
        when(jdbc.query(eq(EmployeeSessionController.SCOPES), any(RowMapper.class), eq(ACTOR)))
                .thenAnswer(call -> List.of(call.<RowMapper<?>>getArgument(1).mapRow(rs, 0)));

        var result = new EmployeeSessionController(jdbc).session(
                new TrustedActorAuthenticationToken(new AuthenticatedActor(ACTOR)));
        assertEquals("no-store", result.getHeaders().getCacheControl());
        assertEquals(ACTOR, result.getBody().actorId());
        var scope = result.getBody().scopes().getFirst();
        assertEquals(store, scope.storeId());
        assertEquals(warehouse, scope.warehouseId());
        assertEquals(List.of("inventory.receive"), scope.permissions());
        verify(permissions).free();
    }

    @Test
    void noTrustedActorOrNoActiveAssignmentIsDenied() {
        var jdbc = mock(JdbcTemplate.class);
        var controller = new EmployeeSessionController(jdbc);
        assertThrows(AccessDeniedException.class, () -> controller.session(null));
        verifyNoInteractions(jdbc);
        when(jdbc.query(eq(EmployeeSessionController.SCOPES), any(RowMapper.class), eq(ACTOR)))
                .thenReturn(List.of());
        assertThrows(AccessDeniedException.class, () -> controller.session(
                new TrustedActorAuthenticationToken(new AuthenticatedActor(ACTOR))));
    }

    @Test
    void routeNeedsPostgresqlAndFlagAndIsExcludedFromLocalDemo() {
        var context = new ApplicationContextRunner()
                .withUserConfiguration(EmployeeSessionController.class)
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));
        context.withPropertyValues("sasms.security.employee-session.enabled=true")
                .run(app -> assertNull(app.getBeanProvider(EmployeeSessionController.class).getIfAvailable()));
        var pg = context.withInitializer(app -> app.getEnvironment().setActiveProfiles("postgresql"));
        pg.run(app -> assertNull(app.getBeanProvider(EmployeeSessionController.class).getIfAvailable()));
        pg.withPropertyValues("sasms.security.employee-session.enabled=true")
                .run(app -> assertNotNull(app.getBean(EmployeeSessionController.class)));
        context.withInitializer(app -> app.getEnvironment().setActiveProfiles("postgresql", "local-demo"))
                .withPropertyValues("sasms.security.employee-session.enabled=true")
                .run(app -> assertNull(app.getBeanProvider(EmployeeSessionController.class).getIfAvailable()));
    }
}
