package com.smartelectronicsupermarket.online.controller;

import java.util.Set;
import com.smartelectronicsupermarket.online.service.OnlineSandboxPaymentService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

@TestConfiguration(proxyBeanMethods = false)
@Conditional(SandboxPaymentTestConfiguration.ApprovedProfiles.class)
@ConditionalOnProperty(name = "sasms.features.online-payment-sandbox.enabled", havingValue = "true")
public class SandboxPaymentTestConfiguration {
    @Bean
    OnlineSandboxPaymentController onlineSandboxPaymentController(OnlineSandboxPaymentService service) {
        return new OnlineSandboxPaymentController(service);
    }

    static final class ApprovedProfiles implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var profiles = Set.of(context.getEnvironment().getActiveProfiles());
            return profiles.equals(Set.of("phase5-sandbox-test"))
                    || profiles.equals(Set.of("phase5-sandbox-test", "postgresql"));
        }
    }
}
