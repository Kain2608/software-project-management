package com.smartelectronicsupermarket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IsolatedPostgresTest {
    private static final UUID MARKER = UUID.randomUUID();
    private static final String URL = "jdbc:postgresql://127.0.0.1:15451/sasms_phase51_e2e";
    private static final OffsetDateTime STARTED = OffsetDateTime.parse("2026-01-01T00:00:00Z");

    private static Map<String, String> config() {
        return new HashMap<>(Map.of(
                "SASMS_DB_URL", URL, "SASMS_IT_ADMIN_URL", URL,
                "SASMS_DB_USERNAME", "phase51_runtime", "SASMS_IT_ADMIN_USERNAME", "postgres",
                "SASMS_DB_PASSWORD", "mock", "SASMS_IT_ADMIN_PASSWORD", "mock",
                "SASMS_IT_INSTANCE_MARKER", MARKER.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"postgres:bad", "jdbc:postgresql://localhost:15451/sasms_phase51_e2e",
            "jdbc:postgresql://127.0.0.1:15452/sasms_phase51_e2e",
            "jdbc:postgresql://127.0.0.1:15451/arbitrary_local", "jdbc:postgresql://127.0.0.1:15435/sasms_demo",
            "jdbc:postgresql://127.0.0.1:15451/sasms_phase51_e2e?options=x",
            "jdbc:postgresql://127.0.0.1:15451,127.0.0.1:15435/sasms_phase51_e2e"})
    void rejectsBothDatasourceOverridesBeforeNetwork(String url) {
        for (String key : new String[]{"SASMS_DB_URL", "SASMS_IT_ADMIN_URL"}) {
            var config = config();
            config.put(key, url);
            assertRejectedWithoutConnection(config);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SASMS_DB_URL", "SASMS_IT_ADMIN_URL", "SASMS_DB_PASSWORD", "SASMS_IT_ADMIN_PASSWORD",
            "SASMS_DB_USERNAME", "SASMS_IT_ADMIN_USERNAME", "SASMS_IT_INSTANCE_MARKER"})
    void requiresAllConfiguration(String key) {
        var config = config();
        config.remove(key);
        assertRejectedWithoutConnection(config);
    }

    @Test
    void rejectsWrongAccountAndInvalidMarkerBeforeNetwork() {
        var wrongAccount = config();
        wrongAccount.put("SASMS_DB_USERNAME", "tv4_demo_app");
        assertRejectedWithoutConnection(wrongAccount);
        var badMarker = config();
        badMarker.put("SASMS_IT_INSTANCE_MARKER", "malformed");
        assertRejectedWithoutConnection(badMarker);
    }

    @Test
    void rejectsDifferentInstancesAndNeverMakesEitherConnectionWritable() throws Exception {
        var admin = session("postgres", MARKER, STARTED);
        var runtime = session("phase51_runtime", MARKER, STARTED.plusSeconds(1));
        assertThrows(IllegalStateException.class, () -> guard(admin, runtime).adminConnection());
        verify(admin.statement()).executeQuery(contains("instance_marker"));
        verify(admin.statement(), never()).execute(anyString());
        verify(runtime.statement(), never()).execute(anyString());
        verify(admin.connection()).close();
    }

    @Test
    void rejectsMissingMarkerBeforeWritableConnectionOrSeed() throws Exception {
        var admin = session("postgres", MARKER, STARTED);
        var runtime = session("phase51_runtime", MARKER, STARTED);
        when(admin.statement().executeQuery(anyString())).thenThrow(new SQLException("marker table absent"));
        assertThrows(SQLException.class, () -> guard(admin, runtime).adminConnection());
        verify(admin.statement(), never()).execute(anyString());
        verify(admin.connection()).close();
    }

    @Test
    void rejectsMarkerMismatchBeforeWritableConnectionOrSeed() throws Exception {
        var admin = session("postgres", UUID.randomUUID(), STARTED);
        var runtime = session("phase51_runtime", MARKER, STARTED);
        assertThrows(IllegalStateException.class, () -> guard(admin, runtime).adminConnection());
        verify(admin.statement(), never()).execute(anyString());
        verify(admin.connection()).close();
    }

    @Test
    void opensOnlyTheAttestedSessionForWrites() throws Exception {
        var admin = session("postgres", MARKER, STARTED);
        var runtime = session("phase51_runtime", MARKER, STARTED);
        try (var connection = guard(admin, runtime).adminConnection()) {
            assertSame(admin.connection(), connection);
            var order = inOrder(admin.statement(), runtime.statement(), admin.connection());
            order.verify(admin.statement()).executeQuery(contains("instance_marker"));
            order.verify(runtime.statement()).executeQuery(contains("instance_marker"));
            order.verify(admin.statement()).execute("SET default_transaction_read_only = off");
            order.verify(admin.connection()).commit();
            verify(runtime.statement(), never()).execute(anyString());
        }
    }

    private static void assertRejectedWithoutConnection(Map<String, String> config) {
        var connector = mock(IsolatedPostgres.Connector.class);
        assertThrows(IllegalStateException.class,
                () -> new IsolatedPostgres(IsolatedPostgres.Target.PHASE5, config, connector));
        verifyNoInteractions(connector);
    }

    private static IsolatedPostgres guard(Session admin, Session runtime) {
        return new IsolatedPostgres(IsolatedPostgres.Target.PHASE5, config(), (url, properties) -> {
            assertEquals(URL, url);
            assertEquals("-c default_transaction_read_only=on", properties.getProperty("options"));
            return switch (properties.getProperty("user")) {
                case "postgres" -> admin.connection();
                case "phase51_runtime" -> runtime.connection();
                default -> throw new AssertionError("Unexpected PostgreSQL account");
            };
        });
    }

    private static Session session(String user, UUID marker, OffsetDateTime started) throws Exception {
        var connection = mock(Connection.class);
        var statement = mock(Statement.class);
        var row = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(row.next()).thenReturn(true, false);
        when(row.getString(1)).thenReturn("sasms_phase51_e2e");
        when(row.getString(2)).thenReturn(user);
        when(row.getString(3)).thenReturn(user);
        when(row.getInt(4)).thenReturn(16);
        when(row.getString(5)).thenReturn("on");
        when(row.getObject(6, OffsetDateTime.class)).thenReturn(started);
        when(row.getLong(7)).thenReturn(42L);
        when(row.getObject(8, UUID.class)).thenReturn(marker);
        when(row.getString(9)).thenReturn("PHASE5");
        when(row.getInt(10)).thenReturn(5432);
        return new Session(connection, statement);
    }

    private record Session(Connection connection, Statement statement) {}
}
