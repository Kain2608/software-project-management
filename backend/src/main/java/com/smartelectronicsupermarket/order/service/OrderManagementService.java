package com.smartelectronicsupermarket.order.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.order.data.OrderManagementDataAccess;
import com.smartelectronicsupermarket.order.dto.CustomerListResponse;
import com.smartelectronicsupermarket.order.dto.CustomerLookupResponse;
import com.smartelectronicsupermarket.order.dto.OrderActionResponse;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse;
import com.smartelectronicsupermarket.order.dto.OrderListResponse;
import com.smartelectronicsupermarket.order.dto.OrderSummaryResponse;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderManagementService {

    private static final int MAX_LIMIT = 100;
    private static final Set<String> ALLOWED_CHANNELS = Set.of("POS", "ONLINE");
    private static final Set<String> ALLOWED_STATUSES = Set.of("DRAFT", "RESERVED", "PAID", "CANCELLED");

    private final OrderManagementDataAccess dataAccess;
    private final PermissionChecker permissionChecker;
    private final OnlineAssistedOrderDataAccess onlineOrders;

    public OrderManagementService(
            OrderManagementDataAccess dataAccess,
            PermissionChecker permissionChecker,
            OnlineAssistedOrderDataAccess onlineOrders) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
        this.onlineOrders = onlineOrders;
    }

    public CustomerListResponse listCustomers(UUID actorId, UUID storeId, String query, int limit) {
        requireActor(actorId);
        if (limit < 1 || limit > 50) {
            throw new IllegalArgumentException("limit must be between 1 and 50");
        }
        boolean allowed = storeId != null
                ? permissionChecker.hasPermission(actorId, "sales.read", storeId)
                : dataAccess.hasAnyStoreSalesRead(actorId);
        if (!allowed) {
            throw new AccessDeniedException("sales.read permission is required to search customers");
        }
        List<CustomerLookupResponse> items = dataAccess.findCustomers(actorId, storeId, normalizeQuery(query), limit);
        return new CustomerListResponse(items, items.size());
    }

    public OrderListResponse listOrders(
            UUID actorId,
            UUID storeId,
            String channel,
            String status,
            String query,
            int limit,
            int offset) {
        requireActor(actorId);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative");
        }
        if (storeId != null && !permissionChecker.hasPermission(actorId, "sales.read", storeId)) {
            throw new AccessDeniedException("sales.read permission is missing for requested store");
        }
        if (storeId == null && !dataAccess.hasAnyStoreSalesRead(actorId)) {
            throw new AccessDeniedException("sales.read permission is required");
        }
        String normalizedChannel = normalizeEnum(channel, ALLOWED_CHANNELS, "channel");
        String normalizedStatus = normalizeEnum(status, ALLOWED_STATUSES, "status");
        String normalizedQuery = normalizeQuery(query);

        List<OrderSummaryResponse> items = dataAccess.listOrders(
                actorId, storeId, normalizedChannel, normalizedStatus, normalizedQuery, limit, offset)
                .stream().map(order -> permissionChecker.hasPermission(actorId, "payments.read", order.storeId())
                        ? order : order.withoutPaymentDetails()).toList();
        long total = dataAccess.countOrders(
                actorId, storeId, normalizedChannel, normalizedStatus, normalizedQuery);
        return new OrderListResponse(items, items.size(), total, limit, offset);
    }

    public OrderDetailResponse getOrderDetail(UUID actorId, UUID orderId) {
        requireActor(actorId);
        requireOrder(orderId);
        UUID storeId = dataAccess.findOrderStoreId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        if (!permissionChecker.hasPermission(actorId, "sales.read", storeId)) {
            throw new AccessDeniedException("sales.read permission is missing for order store");
        }
        OrderSummaryResponse summary = dataAccess.findOrderSummary(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        boolean canReadPayments = permissionChecker.hasPermission(actorId, "payments.read", storeId);
        return new OrderDetailResponse(
                canReadPayments ? summary : summary.withoutPaymentDetails(),
                dataAccess.findOrderItems(orderId),
                dataAccess.findOrderDevices(orderId),
                canReadPayments ? dataAccess.findOrderPayments(orderId) : List.of(),
                dataAccess.findOrderDeliveries(orderId),
                canReadPayments ? dataAccess.findOrderInvoice(orderId).orElse(null) : null,
                dataAccess.findOrderTimeline(orderId));
    }

    @Transactional
    public OrderActionResponse cancelOrder(UUID actorId, UUID orderId) {
        requireActor(actorId);
        requireOrder(orderId);
        authorizeCheckout(actorId, orderId, "cancel an order");
        onlineOrders.lockOrderPayment(orderId);
        authorizeCheckout(actorId, orderId, "cancel an order");
        dataAccess.cancelOrder(orderId, actorId);
        OrderSummaryResponse updated = dataAccess.findOrderSummary(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        return new OrderActionResponse(
                orderId,
                updated.status(),
                false,
                "Order cancelled and held inventory released");
    }

    @Transactional
    public OrderActionResponse expireOrder(UUID actorId, UUID orderId) {
        requireActor(actorId);
        requireOrder(orderId);
        authorizeCheckout(actorId, orderId, "expire an order hold");
        onlineOrders.lockOrderPayment(orderId);
        authorizeCheckout(actorId, orderId, "expire an order hold");
        boolean expired = dataAccess.expireOrderReservation(orderId, actorId);
        OrderSummaryResponse updated = dataAccess.findOrderSummary(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        String message = expired
                ? "Expired order hold released back to IN_STOCK"
                : "Order hold is still active, already terminal, or protected by a pending/captured payment";
        return new OrderActionResponse(orderId, updated.status(), expired, message);
    }

    private void authorizeCheckout(UUID actorId, UUID orderId, String action) {
        UUID storeId = dataAccess.findOrderStoreId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        if (!permissionChecker.hasPermission(actorId, "sales.checkout", storeId)) {
            throw new AccessDeniedException("sales.checkout permission is required to " + action);
        }
    }

    private static void requireActor(UUID actorId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
    }

    private static void requireOrder(UUID orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("orderId is required");
        }
    }

    private static String normalizeQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 80) {
            throw new PosOrderValidationException("Search query cannot exceed 80 characters", "query");
        }
        return trimmed;
    }

    private static String normalizeEnum(String raw, Set<String> allowed, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.strip().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new PosOrderValidationException("Unsupported " + field + " filter value", field);
        }
        return normalized;
    }
}
