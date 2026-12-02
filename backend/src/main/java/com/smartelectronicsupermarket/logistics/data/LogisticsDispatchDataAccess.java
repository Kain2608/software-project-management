package com.smartelectronicsupermarket.logistics.data;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse.DeliveryAuditEvent;
import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse.DeliveryDeviceItem;
import com.smartelectronicsupermarket.logistics.dto.DeliverySummaryResponse;
import com.smartelectronicsupermarket.logistics.dto.PendingDeliveryOrderResponse;
import com.smartelectronicsupermarket.logistics.dto.TechnicianOptionResponse;

public interface LogisticsDispatchDataAccess {

    boolean hasAnyStorePermission(UUID actorId, String permissionCode);

    Optional<DeliveryAccessContext> findDeliveryAccessContext(UUID deliveryId);

    List<PendingDeliveryOrderResponse> findPendingOrders(UUID actorId, UUID storeId, int limit, int offset);

    List<TechnicianOptionResponse> findTechnicians(UUID actorId, UUID storeId);

    List<DeliverySummaryResponse> listDeliveries(
            UUID actorId,
            UUID storeId,
            String status,
            UUID technicianId,
            int limit,
            int offset);

    Optional<DeliverySummaryResponse> findDeliverySummary(UUID deliveryId);

    List<DeliveryDeviceItem> findDeliveryDevices(UUID deliveryId);

    List<DeliveryAuditEvent> findDeliveryTimeline(UUID deliveryId);

    record DeliveryAccessContext(UUID storeId, UUID technicianId) {
    }
}
