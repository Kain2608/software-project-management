package com.smartelectronicsupermarket.common.controller;

import java.util.Map;
import java.util.Set;

import com.smartelectronicsupermarket.online.controller.OnlineSandboxPaymentController;
import com.smartelectronicsupermarket.sms.SmsOutboxWorker;
import com.smartelectronicsupermarket.sms.SmsProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("postgresql & local-demo")
public class LocalDemoReadinessController {
    private final JdbcTemplate jdbc;
    private final ApplicationContext context;
    private final SmsProperties sms;

    public LocalDemoReadinessController(JdbcTemplate jdbc, ApplicationContext context, SmsProperties sms) {
        this.jdbc = jdbc;
        this.context = context;
        this.sms = sms;
    }

    @GetMapping("/api/local-demo/readiness")
    public Map<String, Object> readiness() {
        boolean expectedProfiles = Set.of("postgresql", "local-demo")
                .equals(Set.of(context.getEnvironment().getActiveProfiles()));
        boolean workerEnabled = !context.getBeansOfType(SmsOutboxWorker.class).isEmpty();
        if (!expectedProfiles || sms.mode() != SmsProperties.Mode.MOCK
                || !Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT current_database() = 'sasms_demo'
                           AND current_user = 'tv4_demo_app'
                           AND current_setting('TimeZone') = 'Asia/Ho_Chi_Minh'
                           AND (NOT ? OR (
                               has_function_privilege('sasms.claim_sms_notification(uuid)', 'EXECUTE')
                               AND has_function_privilege(
                                   'sasms.finish_sms_notification(uuid,integer,text,text,text)', 'EXECUTE')
                           ))
                        """, Boolean.class, workerEnabled))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        return Map.of(
                "status", "UP",
                "smsMode", sms.mode().name(),
                "smsWorker", workerEnabled,
                "sandboxPayment", !context.getBeansOfType(OnlineSandboxPaymentController.class).isEmpty());
    }
}
