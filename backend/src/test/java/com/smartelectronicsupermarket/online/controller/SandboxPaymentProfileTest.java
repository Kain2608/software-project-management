package com.smartelectronicsupermarket.online.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.smartelectronicsupermarket.online.service.OnlineSandboxPaymentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SandboxPaymentProfileTest {
    private static final String ENABLED = "sasms.features.online-payment-sandbox.enabled=";
    private final ApplicationContextRunner runtime = new ApplicationContextRunner()
            .withBean(OnlineSandboxPaymentService.class, () -> mock(OnlineSandboxPaymentService.class))
            .withUserConfiguration(OnlineSandboxPaymentController.class);

    @ParameterizedTest
    @ValueSource(strings = {"production", "prod", "staging", "arbitrary", "local-demo",
            "phase5-sandbox-test", "phase5-sandbox-test,postgresql",
            "local-demo,postgresql,staging", "local-demo,postgresql,arbitrary",
            "phase5-sandbox-test,postgresql,production", "phase5-sandbox-test,local-demo,postgresql"})
    void noControllerOnUnexpectedProfileCombinations(String profiles) {
        var context = profiles(runtime, profiles).withPropertyValues(ENABLED + "true");
        context.run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
        if (!profiles.equals("phase5-sandbox-test") && !profiles.equals("phase5-sandbox-test,postgresql")) {
            context.withUserConfiguration(SandboxPaymentTestConfiguration.class)
                    .run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
        }
    }

    @Test
    void defaultProfileEvenWithFlagEnabledHasNoController() {
        runtime.withPropertyValues(ENABLED + "true")
                .run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
    }

    @Test
    void approvedLocalDemoRequiresExplicitFlag() {
        var context = profiles(runtime, "postgresql,local-demo");
        context.run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
        context.withPropertyValues(ENABLED + "false")
                .run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
        context.withPropertyValues(ENABLED + "true")
                .run(app -> assertThat(app).hasSingleBean(OnlineSandboxPaymentController.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"phase5-sandbox-test", "postgresql,phase5-sandbox-test"})
    void approvedTestProfileRequiresTestClasspathImport(String profiles) {
        var context = profiles(runtime, profiles).withUserConfiguration(SandboxPaymentTestConfiguration.class);
        context.run(app -> assertThat(app).doesNotHaveBean(OnlineSandboxPaymentController.class));
        context.withPropertyValues(ENABLED + "true")
                .run(app -> assertThat(app).hasSingleBean(OnlineSandboxPaymentController.class));
    }

    private static ApplicationContextRunner profiles(ApplicationContextRunner runner, String profiles) {
        return runner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles.split(",")));
    }
}
