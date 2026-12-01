package com.smartelectronicsupermarket.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartelectronicsupermarket.ai.adapter.GeminiAdapter;
import com.smartelectronicsupermarket.ai.adapter.OpenAiAdapter;
import com.smartelectronicsupermarket.ai.summary.MockSpecSummaryLlm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AiMockPolicyTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(OpenAiAdapter.class, GeminiAdapter.class, MockSpecSummaryLlm.class);

    @ParameterizedTest
    @ValueSource(strings = {"production", "prod", "staging", "arbitrary", "local-demo",
            "postgresql", "postgresql,local-demo,production", "postgresql,local-demo,custom"})
    void mockCannotLoadOutsideApprovedDemoEvenWhenFlagIsOn(String profiles) {
        context.withPropertyValues("sasms.ai.mock.enabled=true")
                .withInitializer(app -> app.getEnvironment().setActiveProfiles(profiles.split(",")))
                .run(app -> {
                    assertThat(app).doesNotHaveBean(OpenAiAdapter.class);
                    assertThat(app).doesNotHaveBean(GeminiAdapter.class);
                    assertThat(app).doesNotHaveBean(MockSpecSummaryLlm.class);
                });
    }

    @Test
    void mockNeedsExactProfilesAndExplicitOptIn() {
        context.withPropertyValues("sasms.ai.mock.enabled=true")
                .run(app -> assertThat(app).doesNotHaveBean(MockSpecSummaryLlm.class));
        var local = context.withInitializer(app -> app.getEnvironment().setActiveProfiles("local-demo", "postgresql"));
        local.run(app -> assertThat(app).doesNotHaveBean(MockSpecSummaryLlm.class));
        local.withPropertyValues("sasms.ai.mock.enabled=true").run(app -> {
            assertThat(app).hasSingleBean(OpenAiAdapter.class);
            assertThat(app).hasSingleBean(GeminiAdapter.class);
            assertThat(app).hasSingleBean(MockSpecSummaryLlm.class);
        });
    }
}
