package com.smartelectronicsupermarket.order.data;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.order.dto.CustomerLookupResponse;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderDeliveryDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderDeviceDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderInvoiceDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderLineItemDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderPaymentDetail;
import com.smartelectronicsupermarket.order.dto.OrderDetailResponse.OrderTimelineEvent;
import com.smartelectronicsupermarket.order.dto.OrderSummaryResponse;

public interface OrderManagementDataAccess {

    boolean hasAnyStoreSalesRead(UUID actorId);

    List<CustomerLookupResponse> findCustomers(UUID actorId, UUID storeId, String query, int limit);

    Optional<UUID> findOrderStoreId(UUID orderId);

    List<OrderSummaryResponse> listOrders(
            UUID actorId,
            UUID storeId,
            String channel,
            String status,
            String query,
            int limit,
            int offset);

    long countOrders(
            UUID actorId,
            UUID storeId,
            String channel,
            String status,
            String query);

    Optional<OrderSummaryResponse> findOrderSummary(UUID orderId);

    List<OrderLineItemDetail> findOrderItems(UUID orderId);

    List<OrderDeviceDetail> findOrderDevices(UUID orderId);

    List<OrderPaymentDetail> findOrderPayments(UUID orderId);

    List<OrderDeliveryDetail> findOrderDeliveries(UUID orderId);

    Optional<OrderInvoiceDetail> findOrderInvoice(UUID orderId);

    List<OrderTimelineEvent> findOrderTimeline(UUID orderId);

    void cancelOrder(UUID orderId, UUID actorId);

    boolean expireOrderReservation(UUID orderId, UUID actorId);
}
