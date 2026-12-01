package com.smartelectronicsupermarket.security.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import java.util.Map;

/** Verifies Spring property resolution across default, postgresql, and local-demo profiles. */
class LocalDemoProfileSecurityTest {

    @Test
    void productionDefaultsKeepOptionalFeaturesDisabled() {
        ConfigurableEnvironment env = new StandardEnvironment();
        ConfigDataEnvironmentPostProcessor.applyTo(env, null, new DefaultBootstrapContext());

        assertEquals("false", env.getProperty("sasms.features.pos-serial-api.enabled"));
        assertEquals("false", env.getProperty("sasms.features.pos-order-api.enabled"));
        assertEquals("false", env.getProperty("sasms.features.pos-cash-payment-api.enabled"));
        assertEquals("false", env.getProperty("sasms.features.device-history-api.enabled"));
        assertEquals("false", env.getProperty("sasms.features.store-dashboard-api.enabled"));
        assertNull(env.getProperty("sasms.features.logistics-api.enabled"));
        assertNull(env.getProperty("sasms.sms.worker.enabled"));
    }

    @Test
    void postgresqlAndLocalDemoProfilesBindLoopbackDatasourceAndLoggingSafeguards() {
        ConfigurableEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("postgresql", "local-demo");
        env.getPropertySources().addFirst(new MapPropertySource("test-env", Map.of(
                "SASMS_DB_URL", "jdbc:postgresql://127.0.0.1:15435/sasms_demo",
                "SASMS_DB_USERNAME", "tv4_demo_app",
                "SASMS_DB_PASSWORD", "UnitTestOnlyDbPw#1")));

        ConfigDataEnvironmentPostProcessor.applyTo(env, null, new DefaultBootstrapContext());

        assertEquals("jdbc:postgresql://127.0.0.1:15435/sasms_demo", env.getProperty("spring.datasource.url"));
        assertEquals("tv4_demo_app", env.getProperty("spring.datasource.username"));
        assertEquals("org.postgresql.Driver", env.getProperty("spring.datasource.driver-class-name"));
        assertEquals("127.0.0.1", env.getProperty("server.address"));
        assertEquals("8080", env.getProperty("server.port"));
        assertEquals("false", env.getProperty("spring.mvc.log-request-details"));
        assertEquals("false", env.getProperty("spring.mvc.log-resolved-exception"));
        assertEquals("INFO", env.getProperty("logging.level.org.springframework.web"));
        assertEquals("INFO", env.getProperty("logging.level.org.springframework.web.servlet.mvc.method.annotation"));
        assertEquals("INFO", env.getProperty("logging.level.org.springframework.security"));
        assertEquals("false", env.getProperty("sasms.features.pos-serial-api.enabled"));
        assertNull(env.getProperty("sasms.features.logistics-api.enabled"));
    }
}
