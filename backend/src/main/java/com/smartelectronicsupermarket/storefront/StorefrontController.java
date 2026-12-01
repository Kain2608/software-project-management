package com.smartelectronicsupermarket.storefront;

import java.util.List;
import java.util.UUID;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.smartelectronicsupermarket.ai.summary.SpecRuleSummarizer;
import com.smartelectronicsupermarket.ai.summary.SpecSanitizer;
import com.smartelectronicsupermarket.ai.summary.SpecSummaryResult;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.smartelectronicsupermarket.storefront.StorefrontSecurity.ROOT;

@RestController
@RequestMapping(ROOT)
@Profile("postgresql & !local-demo")
@ConditionalOnProperty(name = "sasms.features.storefront.enabled", havingValue = "true")
class StorefrontController {
    private final StorefrontService store;
    private final boolean checkoutEnabled;

    StorefrontController(StorefrontService store, Environment environment,
            @Value("${sasms.features.storefront-sandbox.enabled:false}") boolean sandboxEnabled) {
        this.store = store;
        this.checkoutEnabled = sandboxEnabled && StorefrontSandbox.isolatedProfile(environment);
    }

    @GetMapping("/catalog")
    List<StorefrontService.Product> catalog(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "0") int offset) {
        return store.catalog(q, null, offset);
    }

    @GetMapping("/catalog/{sku}")
    StorefrontService.Product product(@PathVariable String sku) {
        return store.product(sku);
    }

    @GetMapping("/catalog/{sku}/summary")
    PublicSummary summary(@PathVariable String sku) {
        String json = store.product(sku).specifications().toString();
        Map<String,String> specifications = SpecSanitizer.sanitize(json);
        return new PublicSummary(specifications.isEmpty() ? "INSUFFICIENT_DATA" : "SUCCESS",
                "RULE_FALLBACK", SpecRuleSummarizer.highlights(specifications), specifications,
                SpecSanitizer.fingerprint(json), specifications.isEmpty() ? "Chưa có thông số công khai." : null,
                SpecSummaryResult.DISCLAIMER);
    }

    record PublicSummary(String status,String source,List<String> highlights,Map<String,String> specifications,
            @JsonProperty("specifications_fingerprint") String fingerprint,String notice,String disclaimer) {}

    @GetMapping("/session")
    ResponseEntity<StorefrontService.Name> profile(Authentication authentication) {
        return privateResponse(store.profile(customer(authentication)));
    }

    @GetMapping("/orders")
    ResponseEntity<List<StorefrontService.Order>> orders(Authentication authentication, @RequestParam(defaultValue = "0") int offset) {
        return privateResponse(store.orders(customer(authentication), offset));
    }

    @GetMapping("/orders/{order}")
    ResponseEntity<StorefrontService.OrderDetail> detail(Authentication authentication, @PathVariable UUID order) {
        return privateResponse(store.detail(customer(authentication), order));
    }

    @PostMapping("/orders")
    ResponseEntity<StorefrontService.OrderDetail> create(Authentication authentication, HttpServletRequest http,
            @RequestHeader("Idempotency-Key") UUID key, @RequestBody StorefrontService.Checkout request) {
        if (!checkoutEnabled) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Checkout is not enabled");
        }
        UUID owner = customer(authentication);
        store.limit("checkout-ip", StorefrontService.digest(http.getRemoteAddr()), 30);
        store.limit("checkout-account", owner.toString(), 10);
        return privateResponse(store.checkout(owner, request, key));
    }

    @PostMapping("/orders/{order}/cancel")
    ResponseEntity<Void> cancel(Authentication authentication, @PathVariable UUID order) {
        store.cancel(customer(authentication), order);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    static UUID customer(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof StorefrontSecurity.CustomerPrincipal customer) {
            return customer.id();
        }
        throw new AccessDeniedException("Trusted customer is required");
    }

    static <T> ResponseEntity<T> privateResponse(T payload) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payload);
    }
}
