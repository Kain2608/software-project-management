package com.smartelectronicsupermarket;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Test-only. Every connection is attested in a read-only transaction before it reaches fixture or app code. */
public final class IsolatedPostgres {
    public enum Target {
        SPRINT1(15432, "sasms", "tv4_s1_app_login", "tv4_s1_admin_login"),
        SPRINT2(15433, "sasms", "tv4_s2_app_login", "tv4_s2_admin_login"),
        SMS(15434, "sasms_s3_p42", "tv4_s3_sms_it_login", "sasms_owner"),
        PHASE42(15438, "sasms", "tv4_p42_app_login", "tv4_p42_admin_login"),
        PHASE5(15451, "sasms_phase51_e2e", "phase51_runtime", "postgres");

        private final String url;
        private final String database;
        private final String runtimeUser;
        private final String adminUser;

        Target(int port, String database, String runtimeUser, String adminUser) {
            this.url = "jdbc:postgresql://127.0.0.1:" + port + "/" + database;
            this.database = database;
            this.runtimeUser = runtimeUser;
            this.adminUser = adminUser;
        }
    }

    private record Credentials(String url, String user, String password) {}
    private record Instance(OffsetDateTime startedAt, long databaseOid) {}

    @FunctionalInterface
    interface Connector {
        Connection open(String url, Properties properties) throws SQLException;
    }

    private final Target target;
    private final UUID marker;
    private final Credentials runtime;
    private final Credentials admin;
    private final Connector connector;

    public static IsolatedPostgres configured(Target target) {
        return new IsolatedPostgres(target, System.getenv(), new org.postgresql.Driver()::connect);
    }

    IsolatedPostgres(Target target, Map<String, String> env, Connector connector) {
        this.target = target;
        this.connector = connector;
        runtime = credentials(env, "SASMS_DB_", target.runtimeUser);
        admin = credentials(env, "SASMS_IT_ADMIN_", target.adminUser);
        String supplied = required(env, "SASMS_IT_INSTANCE_MARKER");
        try {
            marker = UUID.fromString(supplied);
        } catch (IllegalArgumentException exception) {
            throw rejected("Invalid isolated PostgreSQL marker");
        }
        if (!marker.toString().equals(supplied) || marker.version() != 4 || marker.variant() != 2) {
            throw rejected("Expected a canonical random UUID marker");
        }
    }

    private Credentials credentials(Map<String, String> env, String prefix, String expectedUser) {
        String url = required(env, prefix + "URL");
        String user = required(env, prefix + "USERNAME");
        if (!target.url.equals(url) || !expectedUser.equals(user)) {
            throw rejected("PostgreSQL URL or account is outside the isolated suite allowlist");
        }
        return new Credentials(url, user, required(env, prefix + "PASSWORD"));
    }

    public static void register(DynamicPropertyRegistry registry, Target target) {
        registry.add("sasms.test.postgres-target", target::name);
        registry.add("spring.sql.init.mode", () -> "never");
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class RuntimeConfiguration {
        @Bean
        DataSource dataSource(Environment environment) throws SQLException {
            Target target = Target.valueOf(environment.getRequiredProperty("sasms.test.postgres-target"));
            var isolated = configured(target);
            isolated.verify();
            return isolated.runtimeDataSource();
        }
    }

    public void verify() throws SQLException {
        try (Connection adminConnection = open(admin);
             Connection runtimeConnection = open(runtime)) {
            sameInstance(attest(adminConnection, admin), attest(runtimeConnection, runtime));
        }
    }

    public Connection adminConnection() throws SQLException {
        return checkedConnection(admin, runtime);
    }

    public Connection runtimeConnection() throws SQLException {
        return checkedConnection(runtime, admin);
    }

    public DataSource runtimeDataSource() {
        return dataSource(false);
    }

    public DataSource adminDataSource() {
        return dataSource(true);
    }

    private DataSource dataSource(boolean useAdmin) {
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                return useAdmin ? adminConnection() : runtimeConnection();
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                throw new SQLException("Overrides are not allowed on the isolated test datasource");
            }
        };
    }

    private Connection checkedConnection(Credentials requested, Credentials peer) throws SQLException {
        Connection session = open(requested);
        try (Connection peerSession = open(peer)) {
            sameInstance(attest(session, requested), attest(peerSession, peer));
            try (var statement = session.createStatement()) {
                statement.execute("SET default_transaction_read_only = off");
            }
            session.commit();
            session.setAutoCommit(true);
        } catch (SQLException | RuntimeException exception) {
            try {
                session.close();
            } catch (SQLException closeException) {
                exception.addSuppressed(closeException);
            }
            throw exception;
        }
        return session;
    }

    private Connection open(Credentials credentials) throws SQLException {
        var options = new Properties();
        options.setProperty("user", credentials.user());
        options.setProperty("password", credentials.password());
        options.setProperty("connectTimeout", "5");
        options.setProperty("socketTimeout", "30");
        options.setProperty("options", "-c default_transaction_read_only=on");
        return connector.open(credentials.url(), options);
    }

    private Instance attest(Connection connection, Credentials credentials) throws SQLException {
        connection.setAutoCommit(false);
        Instance identity;
        try (var statement = connection.createStatement();
             var row = statement.executeQuery("""
                     SELECT current_database(), session_user, current_user,
                            current_setting('server_version_num')::int / 10000,
                            current_setting('transaction_read_only'), pg_postmaster_start_time(),
                            (SELECT oid::bigint FROM pg_database WHERE datname = current_database()),
                            token, suite, inet_server_port()
                     FROM sasms_it_guard.instance_marker
                     """)) {
            if (!row.next() || !target.database.equals(row.getString(1))
                    || !credentials.user().equals(row.getString(2)) || !credentials.user().equals(row.getString(3))
                    || row.getInt(4) != 16 || !"on".equals(row.getString(5))
                    || !marker.equals(row.getObject(8, UUID.class)) || !target.name().equals(row.getString(9))
                    || row.getInt(10) != 5432) {
                throw rejected("Isolated PostgreSQL session does not match its provisioned identity");
            }
            identity = new Instance(row.getObject(6, OffsetDateTime.class), row.getLong(7));
            if (identity.startedAt() == null || identity.databaseOid() <= 0 || row.next()) {
                throw rejected("Isolated PostgreSQL identity must contain one valid marker");
            }
        } finally {
            connection.rollback();
        }
        return identity;
    }

    private static void sameInstance(Instance first, Instance second) {
        if (!first.equals(second)) {
            throw rejected("Admin and runtime PostgreSQL sessions identify different instances");
        }
    }

    private static String required(Map<String, String> env, String key) {
        String value = env.get(key);
        if (value == null || value.isBlank()) {
            throw rejected("Missing isolated PostgreSQL configuration: " + key);
        }
        return value;
    }

    private static IllegalStateException rejected(String message) {
        return new IllegalStateException(message);
    }
}
