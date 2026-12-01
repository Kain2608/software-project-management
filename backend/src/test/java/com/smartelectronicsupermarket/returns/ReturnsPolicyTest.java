package com.smartelectronicsupermarket.returns;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class ReturnsPolicyTest {
    @Test
    void refusesDefaultStagingProductionAndMixedProfiles() {
        var environment = new MockEnvironment();
        for (String[] profiles : new String[][] {
                {}, {"postgresql", "staging"}, {"postgresql", "production"},
                {"postgresql", "returns-lab", "local-demo"}, {"postgresql", "returns-lab", "storefront-lab"}
        }) {
            environment.setActiveProfiles(profiles);
            assertThrows(IllegalStateException.class, () -> ReturnsSandbox.requireLab(environment));
        }
    }

    @Test
    void exactProfileRequiresConfiguredKeyForCallback() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("postgresql", "returns-lab");
        assertDoesNotThrow(() -> ReturnsSandbox.requireLab(environment));
        assertThrows(IllegalStateException.class, () -> new ReturnsSandbox(null,null,environment,""));
    }

    @Test
    void refundFlagOffRejectsBeforeDatabaseCall() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("postgresql", "returns-lab");
        var controller = new ReturnCases(null,null,environment,false);
        var failure = assertThrows(ResponseStatusException.class,
                () -> controller.refund(null,UUID.randomUUID(),UUID.randomUUID(),new ReturnCases.Revision(2)));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,failure.getStatusCode());
    }
}
