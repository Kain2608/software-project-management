package com.smartelectronicsupermarket.online;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.smartelectronicsupermarket.common.web.ResourceConflictException;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess;
import com.smartelectronicsupermarket.online.data.OnlineAssistedOrderDataAccess.OnlineOrderHeader;
import com.smartelectronicsupermarket.online.dto.CreateAssistedOnlineOrderRequest;
import com.smartelectronicsupermarket.online.dto.CreateAssistedOnlineOrderRequest.AssistedOnlineOrderItemRequest;
import com.smartelectronicsupermarket.online.dto.InitiateSandboxPaymentRequest.SandboxPaymentCallbackRequest;
import com.smartelectronicsupermarket.online.service.OnlineAssistedOrderService;
import com.smartelectronicsupermarket.online.service.OnlineSandboxPaymentService;
import com.smartelectronicsupermarket.order.data.OrderManagementDataAccess;
import com.smartelectronicsupermarket.order.service.OrderManagementService;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.access.AccessDeniedException;

class OrderMutationAuthorizationTest {
    private static final UUID ORDER = UUID.randomUUID();
    private static final UUID STORE = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID WAREHOUSE = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();
    private static final String CHECKOUT = "sales.checkout";

    private final OrderManagementDataAccess orders = mock(OrderManagementDataAccess.class);
    private final OnlineAssistedOrderDataAccess online = mock(OnlineAssistedOrderDataAccess.class);
    private final PermissionChecker permissions = mock(PermissionChecker.class);
    private final OrderManagementService management = new OrderManagementService(orders, permissions, online);
    private final OnlineSandboxPaymentService sandbox = new OnlineSandboxPaymentService(online, permissions);

    private enum Operation { CANCEL, EXPIRE, INITIATE, CALLBACK }

    static Stream<Arguments> operations() {
        return Stream.of(Operation.values())
                .flatMap(operation -> Stream.of(Arguments.of(operation, false), Arguments.of(operation, true)));
    }

    @ParameterizedTest
    @MethodSource("operations")
    void deniesUnauthorizedActorAndRechecksAfterLock(Operation operation, boolean revokeAfterLock) {
        boolean managementOperation = operation == Operation.CANCEL || operation == Operation.EXPIRE;
        if (managementOperation) {
            when(orders.findOrderStoreId(ORDER)).thenReturn(Optional.of(STORE));
        } else {
            when(online.findOrderById(ORDER)).thenReturn(Optional.of(header("ONLINE")));
        }
        if (revokeAfterLock) {
            when(permissions.hasPermission(ACTOR, CHECKOUT, STORE)).thenReturn(true, false);
        }

        assertThrows(AccessDeniedException.class, () -> {
            switch (operation) {
                case CANCEL -> management.cancelOrder(ACTOR, ORDER);
                case EXPIRE -> management.expireOrder(ACTOR, ORDER);
                case INITIATE -> sandbox.initiateSandboxPayment(ORDER, "BANK_TRANSFER", ACTOR);
                case CALLBACK -> sandbox.applySandboxCallback(
                        ORDER, UUID.randomUUID(), new SandboxPaymentCallbackRequest("CAPTURED", null, null), ACTOR);
            }
        });

        var events = inOrder(permissions, online, orders);
        events.verify(permissions).hasPermission(ACTOR, CHECKOUT, STORE);
        if (revokeAfterLock) {
            events.verify(online).lockOrderPayment(ORDER);
            if (managementOperation) {
                events.verify(orders).findOrderStoreId(ORDER);
            } else {
                events.verify(online).findOrderById(ORDER);
            }
            events.verify(permissions).hasPermission(ACTOR, CHECKOUT, STORE);
        } else {
            verify(online, never()).lockOrderPayment(ORDER);
        }
        verify(orders, never()).cancelOrder(any(), any());
        verify(orders, never()).expireOrderReservation(any(), any());
        verify(online, never()).findOrderPayments(any());
        verify(online, never()).findPaymentById(any(), any());
    }

    @Test
    void posOrderCannotReplayThroughOnlinePath() {
        when(permissions.hasPermission(ACTOR, CHECKOUT, STORE)).thenReturn(true);
        when(online.isWarehouseInActiveStore(WAREHOUSE, STORE)).thenReturn(true);
        when(online.findOrderByIdempotencyKey(KEY)).thenReturn(Optional.of(header("POS")));
        var service = new OnlineAssistedOrderService(online, permissions);
        var request = new CreateAssistedOnlineOrderRequest(STORE, WAREHOUSE, CUSTOMER, KEY,
                List.of(new AssistedOnlineOrderItemRequest(UUID.randomUUID(), 1)));

        assertThrows(ResourceConflictException.class, () -> service.createAndReserveAssistedOrder(request, ACTOR));
        verify(online, never()).findOrderItems(any());
        verify(online, never()).insertDraftOnlineOrder(any(), any(), any(), any(), any(), any(), any());
        verify(online, never()).completeSale(any(), any());
    }

    private static OnlineOrderHeader header(String channel) {
        return new OnlineOrderHeader(ORDER, "TEST", KEY, STORE, WAREHOUSE, CUSTOMER, "Fixture", null, channel,
                "RESERVED", BigDecimal.ONE, ACTOR, Instant.now().plusSeconds(600), Instant.now());
    }
}
