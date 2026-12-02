package com.smartelectronicsupermarket.storefront;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ApiSecurityExceptionHandler;
import com.smartelectronicsupermarket.security.config.SasmsJwtDecoderFactory;
import com.smartelectronicsupermarket.security.config.SasmsJwtProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@Profile("postgresql & !local-demo")
@ConditionalOnProperty(name = "sasms.features.storefront.enabled", havingValue = "true")
class StorefrontSecurity {
    static final String ROOT = "/api/v1/storefront";
    static final String AUDIENCE = "sasms-storefront-api";
    static final String CALLBACK = ROOT + "/sandbox/callback";

    @Bean
    @Order(1)
    SecurityFilterChain storefrontChain(HttpSecurity http, JdbcTemplate jdbc,
            SasmsJwtDecoderFactory factory, SasmsJwtProperties staff, ApiSecurityExceptionHandler errors,
            @Value("${sasms.storefront.issuer:}") String issuer,
            @Value("${sasms.storefront.jwks-uri:}") String jwks) throws Exception {
        SasmsJwtProperties customer = new SasmsJwtProperties(issuer, AUDIENCE, jwks);
        customer.validateConfigurationState();
        if (!staff.isConfigured() || URI.create(staff.issuer()).normalize().equals(URI.create(issuer).normalize())
                || AUDIENCE.equals(staff.audience()) || !sameOrigin(URI.create(issuer), URI.create(jwks))) {
            throw new IllegalStateException("Storefront requires a distinct trusted customer issuer and audience");
        }
        var decoder = factory.create(customer);
        return http.securityMatcher(ROOT, ROOT + "/**")
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, ROOT + "/catalog", ROOT + "/catalog/*", ROOT + "/catalog/*/summary").permitAll()
                        .requestMatchers(HttpMethod.POST, CALLBACK).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(errors).accessDeniedHandler(errors)
                        .jwt(jwt -> jwt.decoder(token -> {
                            var claims = decoder.decode(token);
                            if (claims.getAudience().contains(staff.audience())) {
                                throw new BadJwtException("Mixed identity audiences");
                            }
                            return claims;
                        }).jwtAuthenticationConverter(jwtToken -> {
                            if (jwtToken.getSubject() == null || jwtToken.getSubject().isBlank()) {
                                throw new BadCredentialsException("Customer subject is required");
                            }
                            try {
                                var customers = jdbc.queryForList("""
                                        SELECT customer_id FROM storefront.identities WHERE issuer=? AND subject=?
                                        """, UUID.class, issuer, jwtToken.getSubject());
                                if (customers.size() != 1) throw new BadCredentialsException("Customer identity is unavailable");
                                return UsernamePasswordAuthenticationToken.authenticated(
                                        new CustomerPrincipal(customers.getFirst()), null, List.of());
                            } catch (DataAccessException error) {
                                throw new BadCredentialsException("Customer identity is unavailable");
                            }
                        })))
                .build();
    }

    private static boolean sameOrigin(URI issuer, URI jwks) {
        return issuer.getScheme().equalsIgnoreCase(jwks.getScheme())
                && issuer.getHost().equalsIgnoreCase(jwks.getHost()) && issuer.getPort() == jwks.getPort();
    }

    record CustomerPrincipal(UUID id) {}
}
