package com.smartelectronicsupermarket.online.data;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse.AllocatedDevice;
import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse.LineItem;

public interface OnlineAssistedOrderDataAccess {

    boolean isWarehouseInActiveStore(UUID warehouseId, UUID storeId);

    Optional<CustomerIdentity> findCustomer(UUID customerId, UUID storeId);

    Optional<CatalogProductInfo> findProduct(UUID productId);

    Optional<OnlineOrderHeader> findOrderByIdempotencyKey(UUID idempotencyKey);

    Optional<OnlineOrderHeader> findOrderById(UUID orderId);

    void lockByIdempotencyKey(UUID idempotencyKey);

    void insertDraftOnlineOrder(
            UUID orderId,
            String orderCode,
            UUID idempotencyKey,
            UUID storeId,
            UUID warehouseId,
            UUID customerId,
            UUID actorId);

    void insertOrderItem(UUID itemId, UUID orderId, UUID productId, int quantity, BigDecimal unitPrice);

    List<UUID> lockAvailableDeviceIds(UUID warehouseId, UUID productId, int quantity);

    void insertOrderDevice(UUID orderItemId, UUID orderId, UUID productId, UUID deviceId);

    void reserveOrder(UUID orderId, UUID actorId);

    List<LineItem> findOrderItems(UUID orderId);

    List<AllocatedDevice> findAllocatedDevices(UUID orderId);

    // Sandbox payment methods
    void lockOrderPayment(UUID orderId);

    Optional<PaymentRecord> findPaymentById(UUID orderId, UUID paymentId);

    List<PaymentRecord> findOrderPayments(UUID orderId);

    void insertPendingPayment(UUID paymentId, UUID orderId, String method, BigDecimal amount, String providerReference);

    int markPaymentCaptured(UUID paymentId, UUID actorId);

    int markPaymentFailed(UUID paymentId);

    void completeSale(UUID orderId, UUID actorId);

    Optional<String> findInvoiceNumber(UUID orderId);

    record CustomerIdentity(UUID id, String fullName, String phone) {
    }

    record CatalogProductInfo(UUID id, String sku, String name, BigDecimal listPrice, boolean active) {
    }

    record OnlineOrderHeader(
            UUID id,
            String code,
            UUID idempotencyKey,
            UUID storeId,
            UUID warehouseId,
            UUID customerId,
            String customerName,
            String customerPhone,
            String channel,
            String status,
            BigDecimal totalAmount,
            UUID createdBy,
            Instant holdExpiresAt,
            Instant createdAt) {
    }

    record PaymentRecord(
            UUID id,
            UUID orderId,
            String method,
            String status,
            BigDecimal amount,
            String providerReference,
            Instant createdAt,
            Instant capturedAt) {
    }
}
