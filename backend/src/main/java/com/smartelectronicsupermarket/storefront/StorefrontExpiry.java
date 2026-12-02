package com.smartelectronicsupermarket.storefront;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("postgresql & !local-demo")
@ConditionalOnProperty(name = "sasms.features.storefront.enabled", havingValue = "true")
class StorefrontExpiry {
    private final JdbcTemplate jdbc;

    StorefrontExpiry(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelay = 15_000, fixedDelay = 15_000)
    void releaseExpiredHolds() {
        jdbc.queryForObject("SELECT storefront.expire_due()", Integer.class);
    }
}
