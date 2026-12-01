package com.smartelectronicsupermarket.logistics.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.logistics.data.LogisticsDispatchDataAccess;
import com.smartelectronicsupermarket.logistics.data.LogisticsDispatchDataAccess.DeliveryAccessContext;
import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse;
import com.smartelectronicsupermarket.logistics.dto.DeliverySummaryResponse;
import com.smartelectronicsupermarket.logistics.dto.PendingDeliveryOrderResponse;
import com.smartelectronicsupermarket.logistics.dto.TechnicianOptionResponse;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class LogisticsDispatchService {

    private static final int MAX_LIMIT = 100;
    private static final Set<String> ALLOWED_DELIVERY_STATUSES = Set.of(
            "PLANNED", "ASSIGNED", "IN_TRANSIT", "DELIVERED", "FAILED", "CANCELLED");

    private final LogisticsDispatchDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public LogisticsDispatchService(
            LogisticsDispatchDataAccess dataAccess,
            PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    public List<PendingDeliveryOrderResponse> listPendingOrders(UUID actorId, UUID storeId, int limit, int offset) {
        requireActor(actorId);
        validatePagination(limit, offset);
        requireDispatchScope(actorId, storeId);
        return dataAccess.findPendingOrders(actorId, storeId, limit, offset);
    }

    public List<TechnicianOptionResponse> listTechnicians(UUID actorId, UUID storeId) {
        requireActor(actorId);
        requireDispatchScope(actorId, storeId);
        return dataAccess.findTechnicians(actorId, storeId);
    }

    public List<DeliverySummaryResponse> listDeliveries(
            UUID actorId,
            UUID storeId,
            String status,
            UUID technicianId,
            int limit,
            int offset) {
        requireActor(actorId);
        validatePagination(limit, offset);
        if (storeId != null) {
            boolean canManage = permissionChecker.hasPermission(actorId, "logistics.manage", storeId);
            boolean canExecute = permissionChecker.hasPermission(actorId, "logistics.execute", storeId);
            if (!canManage && !canExecute) {
                throw new AccessDeniedException("Logistics permission is missing for requested store");
            }
        } else {
            boolean canManageAny = dataAccess.hasAnyStorePermission(actorId, "logistics.manage");
            boolean canExecuteAny = dataAccess.hasAnyStorePermission(actorId, "logistics.execute");
            if (!canManageAny && !canExecuteAny) {
                throw new AccessDeniedException("Logistics permission is required");
            }
        }
        String normalizedStatus = normalizeStatus(status);
        return dataAccess.listDeliveries(actorId, storeId, normalizedStatus, technicianId, limit, offset);
    }

    public DeliveryDetailResponse getDeliveryDetail(UUID actorId, UUID deliveryId) {
        requireActor(actorId);
        if (deliveryId == null) {
            throw new IllegalArgumentException("deliveryId is required");
        }
        DeliveryAccessContext context = dataAccess.findDeliveryAccessContext(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery was not found"));
        boolean canManage = permissionChecker.hasPermission(actorId, "logistics.manage", context.storeId());
        boolean isAssignedTech = actorId.equals(context.technicianId())
                && permissionChecker.hasPermission(actorId, "logistics.execute", context.storeId());
        if (!canManage && !isAssignedTech) {
            throw new AccessDeniedException("Access denied for this delivery record");
        }
        DeliverySummaryResponse summary = dataAccess.findDeliverySummary(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery was not found"));
        return new DeliveryDetailResponse(
                summary,
                dataAccess.findDeliveryDevices(deliveryId),
                dataAccess.findDeliveryTimeline(deliveryId));
    }

    private void requireDispatchScope(UUID actorId, UUID storeId) {
        boolean allowed = storeId != null
                ? permissionChecker.hasPermission(actorId, "logistics.manage", storeId)
                : dataAccess.hasAnyStorePermission(actorId, "logistics.manage");
        if (!allowed) {
            throw new AccessDeniedException("logistics.manage permission is required");
        }
    }

    private static void requireActor(UUID actorId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
    }

    private static void validatePagination(int limit, int offset) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative");
        }
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.strip().toUpperCase(Locale.ROOT);
        if (!ALLOWED_DELIVERY_STATUSES.contains(normalized)) {
            throw new PosOrderValidationException("Unsupported delivery status filter", "status");
        }
        return normalized;
    }
}
