package com.smartelectronicsupermarket.order.controller;

import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.order.dto.CustomerListResponse;
import com.smartelectronicsupermarket.order.dto.OrderActionResponse;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse;
import com.smartelectronicsupermarket.order.dto.OrderListResponse;
import com.smartelectronicsupermarket.order.service.OrderManagementService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(
        prefix = "sasms.features.order-management-api",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class OrderManagementController {

    private final OrderManagementService service;

    public OrderManagementController(OrderManagementService service) {
        this.service = service;
    }

    @GetMapping("/customers")
    public CustomerListResponse listCustomers(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "20") int limit,
            Authentication authentication) {
        return service.listCustomers(TrustedActorAccess.actorId(authentication), storeId, query, limit);
    }

    @GetMapping("/orders")
    public OrderListResponse listOrders(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        return service.listOrders(
                TrustedActorAccess.actorId(authentication),
                storeId,
                channel,
                status,
                query,
                limit,
                offset);
    }

    @GetMapping("/orders/{orderId}")
    public OrderDetailResponse getOrderDetail(
            @PathVariable UUID orderId,
            Authentication authentication) {
        return service.getOrderDetail(TrustedActorAccess.actorId(authentication), orderId);
    }

    @PostMapping("/orders/{orderId}/cancel")
    public OrderActionResponse cancelOrder(
            @PathVariable UUID orderId,
            Authentication authentication) {
        return service.cancelOrder(TrustedActorAccess.actorId(authentication), orderId);
    }

    @PostMapping("/orders/{orderId}/expire")
    public OrderActionResponse expireOrder(
            @PathVariable UUID orderId,
            Authentication authentication) {
        return service.expireOrder(TrustedActorAccess.actorId(authentication), orderId);
    }
}
