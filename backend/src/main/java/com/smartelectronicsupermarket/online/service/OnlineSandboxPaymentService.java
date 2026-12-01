package com.smartelectronicsupermarket.online.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceConflictException;
import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.OnlineOrderHeader;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.PaymentRecord;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest.OnlineSandboxPaymentResponse;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest.SandboxPaymentCallbackRequest;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Simulated sandbox online payment workflow (BANK_TRANSFER / CARD) for ONLINE orders.
 * Clearly labeled SANDBOX_SIMULATED; does not connect to a real gateway or claim HMAC webhook verification.
 */
@Service
public class OnlineSandboxPaymentService {

    static final String SIMULATION_DISCLAIMER =
            "SANDBOX_SIMULATED — Giao dịch mô phỏng nội bộ, không phải giao dịch cổng thanh toán thật";
    private static final Set<String> ALLOWED_ONLINE_METHODS = Set.of("BANK_TRANSFER", "CARD");
    private static final Set<String> ALLOWED_CALLBACK_OUTCOMES = Set.of("CAPTURED", "FAILED", "TIMEOUT");

    private final OnlineAssistedOrderDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public OnlineSandboxPaymentService(
            OnlineAssistedOrderDataAccess dataAccess,
            PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    @Transactional
    public InitiatedPaymentResult initiateSandboxPayment(UUID orderId, String rawMethod, UUID actorId) {
        if (orderId == null || actorId == null) {
            throw new IllegalArgumentException("orderId and actorId are required");
        }
        String method = normalizeMethod(rawMethod);

        authorizeOnlineOrder(orderId, actorId, "Sandbox online payment is allowed only for ONLINE orders");
        dataAccess.lockOrderPayment(orderId);
        OnlineOrderHeader order = authorizeOnlineOrder(orderId, actorId, "Sandbox online payment is allowed only for ONLINE orders");
        requireLiveReservation(order);
        if (order.totalAmount() == null || order.totalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new PosOrderValidationException("Order total amount must be positive", "amount");
        }

        List<PaymentRecord> existingPayments = dataAccess.findOrderPayments(orderId);
        for (PaymentRecord existing : existingPayments) {
            if ("CAPTURED".equals(existing.status())) {
                throw new ResourceConflictException("Order already has a captured payment");
            }
            if ("PENDING".equals(existing.status())) {
                if (!isSandboxPayment(existing) || !method.equals(existing.method())) {
                    throw new ResourceConflictException(
                            "Order already has an active PENDING payment in another method");
                }
                return new InitiatedPaymentResult(
                        toResponse(existing, order, null, true),
                        true);
            }
        }

        UUID paymentId = UUID.randomUUID();
        String providerRef = "SANDBOX-" + paymentId.toString().toUpperCase(Locale.ROOT);
        dataAccess.insertPendingPayment(paymentId, orderId, method, order.totalAmount(), providerRef);

        PaymentRecord created = dataAccess.findPaymentById(orderId, paymentId)
                .orElseThrow(() -> new IllegalStateException("Pending sandbox payment could not be loaded"));
        return new InitiatedPaymentResult(toResponse(created, order, null, false), false);
    }

    @Transactional
    public OnlineSandboxPaymentResponse applySandboxCallback(
            UUID orderId,
            UUID paymentId,
            SandboxPaymentCallbackRequest request,
            UUID actorId) {
        if (orderId == null || paymentId == null || actorId == null) {
            throw new IllegalArgumentException("orderId, paymentId and actorId are required");
        }
        if (request == null || request.outcome() == null || request.outcome().isBlank()) {
            throw new PosOrderValidationException("outcome is required (CAPTURED, FAILED, TIMEOUT)", "outcome");
        }
        String outcome = request.outcome().strip().toUpperCase(Locale.ROOT);
        if (!ALLOWED_CALLBACK_OUTCOMES.contains(outcome)) {
            throw new PosOrderValidationException("Unsupported sandbox callback outcome", "outcome");
        }

        authorizeOnlineOrder(orderId, actorId, "Sandbox callback applies only to ONLINE orders");
        dataAccess.lockOrderPayment(orderId);
        OnlineOrderHeader order = authorizeOnlineOrder(orderId, actorId, "Sandbox callback applies only to ONLINE orders");

        PaymentRecord payment = dataAccess.findPaymentById(orderId, paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment was not found for order"));
        if (!isSandboxPayment(payment)) {
            throw new ResourceNotFoundException("Sandbox payment was not found for order");
        }

        if (request.providerReference() != null
                && !request.providerReference().isBlank()
                && !request.providerReference().strip().equals(payment.providerReference())) {
            throw new ResourceConflictException("Provider reference does not match initiated payment");
        }

        if (request.expectedAmount() != null && request.expectedAmount().compareTo(payment.amount()) != 0) {
            throw new PosOrderValidationException("Callback amount mismatch against server total", "expected_amount");
        }

        String targetDbStatus = "CAPTURED".equals(outcome) ? "CAPTURED" : "FAILED";
        if ("CAPTURED".equals(payment.status())) {
            if ("CAPTURED".equals(targetDbStatus)) {
                String invoiceNumber = dataAccess.findInvoiceNumber(orderId).orElse(null);
                return toResponse(payment, order, invoiceNumber, true);
            }
            throw new ResourceConflictException("Captured payment is immutable");
        }
        if ("FAILED".equals(payment.status())) {
            if ("FAILED".equals(targetDbStatus)) {
                return toResponse(payment, order, null, true);
            }
            throw new ResourceConflictException("Failed payment cannot be captured; initiate a new payment");
        }

        if (!"RESERVED".equals(order.status())) {
            throw new ResourceConflictException("Order state does not allow callback confirmation");
        }
        if (order.totalAmount() == null || order.totalAmount().compareTo(payment.amount()) != 0) {
            throw new ResourceConflictException("Server order total mismatch");
        }

        if ("CAPTURED".equals(targetDbStatus)) {
            requireLiveReservation(order);
            int updated = dataAccess.markPaymentCaptured(paymentId, actorId);
            if (updated != 1) {
                throw new ResourceConflictException("Payment state changed concurrently");
            }
            dataAccess.completeSale(orderId, actorId);
        } else {
            int updated = dataAccess.markPaymentFailed(paymentId);
            if (updated != 1) {
                throw new ResourceConflictException("Payment state changed concurrently");
            }
        }

        OnlineOrderHeader updatedOrder = dataAccess.findOrderById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        PaymentRecord updatedPayment = dataAccess.findPaymentById(orderId, paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment was not found"));
        String invoiceNumber = dataAccess.findInvoiceNumber(orderId).orElse(null);
        return toResponse(updatedPayment, updatedOrder, invoiceNumber, false);
    }

    private OnlineOrderHeader authorizeOnlineOrder(UUID orderId, UUID actorId, String wrongChannelMessage) {
        OnlineOrderHeader order = dataAccess.findOrderById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order was not found"));
        if (!permissionChecker.hasPermission(actorId, "sales.checkout", order.storeId())) {
            throw new AccessDeniedException("sales.checkout permission is required");
        }
        if (!"ONLINE".equals(order.channel()) || order.createdBy() == null) {
            throw new PosOrderValidationException(wrongChannelMessage, "channel");
        }
        return order;
    }

    private static boolean isSandboxPayment(PaymentRecord payment) {
        String id = payment.id().toString().toUpperCase(Locale.ROOT);
        return ALLOWED_ONLINE_METHODS.contains(payment.method())
                && (("SANDBOX-" + id).equals(payment.providerReference())
                    || ("SANDBOX-" + id.substring(0, 8)).equals(payment.providerReference()));
    }

    private static void requireLiveReservation(OnlineOrderHeader order) {
        if (!"RESERVED".equals(order.status()) || order.holdExpiresAt() == null
                || !order.holdExpiresAt().isAfter(Instant.now())) {
            throw new ResourceConflictException("Sandbox payment requires an active reservation");
        }
    }

    private static String normalizeMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            throw new PosOrderValidationException("method is required (BANK_TRANSFER or CARD)", "method");
        }
        String normalized = rawMethod.strip().toUpperCase(Locale.ROOT);
        if (!ALLOWED_ONLINE_METHODS.contains(normalized)) {
            throw new PosOrderValidationException("Online payment method must be BANK_TRANSFER or CARD", "method");
        }
        return normalized;
    }

    private static OnlineSandboxPaymentResponse toResponse(
            PaymentRecord payment,
            OnlineOrderHeader order,
            String invoiceNumber,
            boolean idempotentReplay) {
        return new OnlineSandboxPaymentResponse(
                payment.id(),
                order.id(),
                order.status(),
                payment.method(),
                payment.status(),
                payment.amount(),
                payment.providerReference(),
                invoiceNumber,
                order.holdExpiresAt(),
                payment.createdAt(),
                payment.capturedAt(),
                idempotentReplay,
                true,
                SIMULATION_DISCLAIMER);
    }

    public record InitiatedPaymentResult(OnlineSandboxPaymentResponse response, boolean replayed) {
    }
}
