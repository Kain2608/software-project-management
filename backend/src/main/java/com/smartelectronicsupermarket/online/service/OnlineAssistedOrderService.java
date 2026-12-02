package com.smartelectronicsupermarket.online.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceConflictException;
import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.common.web.SensitiveValueMasker;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.CatalogProductInfo;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.OnlineOrderHeader;
import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse;
import com.smartelectronicsupermarket.online.dto.CreateAssistedOnlineOrderRequest;
import com.smartelectronicsupermarket.online.dto.CreateAssistedOnlineOrderRequest.AssistedOnlineOrderItemRequest;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff-assisted ONLINE order placement backed by V004 30-minute hold semantics.
 * Distinct from customer self-service (blocked awaiting CUSTOMER role & IdP mapping).
 */
@Service
public class OnlineAssistedOrderService {

    private static final int MAX_ITEMS = 20;
    private static final int MAX_QUANTITY_PER_ITEM = 20;

    private final OnlineAssistedOrderDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public OnlineAssistedOrderService(
            OnlineAssistedOrderDataAccess dataAccess,
            PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    @Transactional
    public AssistedOnlineOrderResponse createAndReserveAssistedOrder(
            CreateAssistedOnlineOrderRequest request,
            UUID actorId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        requireField(request.storeId(), "store_id");
        requireField(request.warehouseId(), "warehouse_id");
        if (request.customerId() == null) {
            throw new PosOrderValidationException(
                    "customer_id is required for an assisted online order", "customer_id");
        }
        if (!permissionChecker.hasPermission(actorId, "sales.checkout", request.storeId())) {
            throw new AccessDeniedException(
                    "sales.checkout permission is required at this store to create assisted online orders");
        }
        if (!dataAccess.isWarehouseInActiveStore(request.warehouseId(), request.storeId())) {
            throw new PosOrderValidationException(
                    "Warehouse does not belong to an active store", "warehouse_id");
        }
        if (request.items() == null || request.items().isEmpty() || request.items().size() > MAX_ITEMS) {
            throw new PosOrderValidationException(
                    "Order must contain between 1 and " + MAX_ITEMS + " items", "items");
        }

        UUID idempotencyKey = parseOrGenerateIdempotencyKey(request.idempotencyKey());
        dataAccess.lockByIdempotencyKey(idempotencyKey);

        OnlineOrderHeader existing = dataAccess.findOrderByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            if (!"ONLINE".equals(existing.channel())
                    || !actorId.equals(existing.createdBy())
                    || !request.storeId().equals(existing.storeId())
                    || !request.warehouseId().equals(existing.warehouseId())
                    || !request.customerId().equals(existing.customerId())
                    || !sameItems(request.items(), dataAccess.findOrderItems(existing.id()))) {
                throw new ResourceConflictException("Idempotency key belongs to another order context");
            }
            return toResponse(existing, true);
        }

        dataAccess.findCustomer(request.customerId(), request.storeId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer was not found"));

        Set<UUID> seenProducts = new HashSet<>();
        Map<UUID, CatalogProductInfo> productsById = new HashMap<>();
        for (AssistedOnlineOrderItemRequest item : request.items()) {
            if (item == null || item.productId() == null) {
                throw new PosOrderValidationException("Each item requires a product_id", "items");
            }
            if (!seenProducts.add(item.productId())) {
                throw new PosOrderValidationException("Duplicate product_id in order items", "items");
            }
            if (item.quantity() < 1 || item.quantity() > MAX_QUANTITY_PER_ITEM) {
                throw new PosOrderValidationException(
                        "Item quantity must be between 1 and " + MAX_QUANTITY_PER_ITEM, "items");
            }
            CatalogProductInfo product = dataAccess.findProduct(item.productId())
                    .orElseThrow(() -> new PosOrderValidationException("Product was not found", "items"));
            if (!product.active()) {
                throw new PosOrderValidationException("Inactive SKU cannot be ordered: " + product.sku(), "items");
            }
            productsById.put(product.id(), product);
        }

        UUID orderId = UUID.randomUUID();
        String orderCode = "ONL-" + orderId.toString().substring(0, 8).toUpperCase();
        dataAccess.insertDraftOnlineOrder(
                orderId,
                orderCode,
                idempotencyKey,
                request.storeId(),
                request.warehouseId(),
                request.customerId(),
                actorId);

        List<AssistedOnlineOrderItemRequest> deterministicItems = request.items().stream()
                .sorted(Comparator.comparing(AssistedOnlineOrderItemRequest::productId))
                .toList();

        for (AssistedOnlineOrderItemRequest item : deterministicItems) {
            CatalogProductInfo product = productsById.get(item.productId());
            UUID orderItemId = UUID.randomUUID();
            dataAccess.insertOrderItem(orderItemId, orderId, product.id(), item.quantity(), product.listPrice());

            List<UUID> lockedDeviceIds = dataAccess.lockAvailableDeviceIds(
                    request.warehouseId(), product.id(), item.quantity());
            if (lockedDeviceIds.size() < item.quantity()) {
                throw new ResourceConflictException(
                        "Insufficient IN_STOCK devices available for SKU " + product.sku());
            }
            for (UUID deviceId : lockedDeviceIds) {
                dataAccess.insertOrderDevice(orderItemId, orderId, product.id(), deviceId);
            }
        }

        dataAccess.reserveOrder(orderId, actorId);

        OnlineOrderHeader reserved = dataAccess.findOrderById(orderId)
                .orElseThrow(() -> new IllegalStateException("Reserved online order could not be reloaded"));
        return toResponse(reserved, false);
    }

    private static boolean sameItems(List<AssistedOnlineOrderItemRequest> requested,
            List<AssistedOnlineOrderResponse.LineItem> stored) {
        Map<UUID, Integer> quantities = new HashMap<>();
        for (AssistedOnlineOrderItemRequest item : requested) {
            if (item == null || item.productId() == null
                    || quantities.putIfAbsent(item.productId(), item.quantity()) != null) {
                return false;
            }
        }
        return quantities.size() == stored.size() && stored.stream().allMatch(item ->
                Integer.valueOf(item.quantity()).equals(quantities.get(item.productId())));
    }

    private AssistedOnlineOrderResponse toResponse(OnlineOrderHeader header, boolean replayed) {
        return new AssistedOnlineOrderResponse(
                header.id(),
                header.code(),
                header.idempotencyKey(),
                header.storeId(),
                header.warehouseId(),
                header.customerId(),
                header.customerName(),
                SensitiveValueMasker.maskPhone(header.customerPhone()),
                header.channel(),
                header.status(),
                header.totalAmount(),
                header.holdExpiresAt(),
                header.createdAt(),
                replayed,
                true,
                dataAccess.findOrderItems(header.id()),
                dataAccess.findAllocatedDevices(header.id()));
    }

    private static void requireField(UUID value, String field) {
        if (value == null) {
            throw new PosOrderValidationException(field + " is required", field);
        }
    }

    private static UUID parseOrGenerateIdempotencyKey(Object rawKey) {
        if (rawKey == null) {
            return UUID.randomUUID();
        }
        String text = rawKey.toString().strip();
        if (text.isEmpty()) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException exception) {
            throw new PosOrderValidationException("idempotency_key must be a valid UUID", "idempotency_key");
        }
    }
}
