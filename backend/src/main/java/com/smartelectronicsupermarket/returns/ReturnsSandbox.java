package com.smartelectronicsupermarket.returns;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.SandboxCallbackSignature;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@Profile("postgresql & returns-lab & !local-demo")
@ConditionalOnProperty(name={"sasms.features.returns-api.enabled","sasms.features.returns-sandbox.enabled"},havingValue="true")
class ReturnsSandbox {
    static final String CALLBACK=ReturnCases.ROOT+"/sandbox/callback";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final byte[] key;

    ReturnsSandbox(JdbcTemplate jdbc,ObjectMapper json,Environment env,
            @Value("${sasms.returns.sandbox-secret}") String secret) {
        requireLab(env);
        if (!secret.matches("[a-f0-9]{64}")) throw new IllegalStateException("Returns sandbox requires a 32-byte key");
        this.jdbc=jdbc;
        this.json=json;
        this.key=HexFormat.of().parseHex(secret);
    }

    static void requireLab(Environment environment) {
        if (!Set.of("postgresql","returns-lab").equals(Set.of(environment.getActiveProfiles()))) {
            throw new IllegalStateException("Returns candidate requires the isolated lab profile set");
        }
    }

    @PostMapping(value=CALLBACK,consumes="application/json")
    ResponseEntity<Void> callback(HttpServletRequest request,
            @RequestHeader("X-Sandbox-Timestamp") String timestamp,
            @RequestHeader("X-Sandbox-Signature") String signature) throws IOException {
        byte[] body=request.getInputStream().readNBytes(1025);
        SandboxCallbackSignature.authenticate(timestamp,signature,body,Instant.now().getEpochSecond(),key);
        Event e=json.readValue(body,Event.class);
        if (e.returnId()==null || e.refundId()==null || e.amount()==null || e.amount().signum()<=0
                || e.amount().scale()>2 || e.amount().precision()>14
                || !("CONFIRMED".equals(e.result()) || "FAILED".equals(e.result()))) {
            throw new IllegalArgumentException("Invalid sandbox refund event");
        }
        jdbc.queryForList("SELECT returns_api.refund_result(?,?,?,?)",e.returnId(),e.refundId(),e.amount(),e.result());
        return ResponseEntity.noContent().build();
    }

    record Event(UUID returnId,UUID refundId,BigDecimal amount,String result) {}

    @Configuration(proxyBeanMethods=false)
    @Profile("postgresql & returns-lab & !local-demo")
    @ConditionalOnProperty(name={"sasms.features.returns-api.enabled","sasms.features.returns-sandbox.enabled"},havingValue="true")
    static class CallbackSecurity {
        @Bean
        @Order(2)
        SecurityFilterChain returnsCallback(HttpSecurity http) throws Exception {
            return http.securityMatcher(CALLBACK)
                    .csrf(AbstractHttpConfigurer::disable)
                    .httpBasic(AbstractHttpConfigurer::disable)
                    .formLogin(AbstractHttpConfigurer::disable)
                    .logout(AbstractHttpConfigurer::disable)
                    .requestCache(AbstractHttpConfigurer::disable)
                    .sessionManagement(session->session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(auth->auth.anyRequest().permitAll()).build();
        }
    }
}
