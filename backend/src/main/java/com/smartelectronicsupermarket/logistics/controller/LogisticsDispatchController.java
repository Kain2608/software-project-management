package com.smartelectronicsupermarket.logistics.controller;

import java.util.List;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.logistics.dto.DeliveryDetailResponse;
import com.smartelectronicsupermarket.logistics.dto.DeliverySummaryResponse;
import com.smartelectronicsupermarket.logistics.dto.PendingDeliveryOrderResponse;
import com.smartelectronicsupermarket.logistics.dto.TechnicianOptionResponse;
import com.smartelectronicsupermarket.logistics.service.LogisticsDispatchService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Companion dispatch and read APIs for Sprint 3 logistics without modifying the
 * existing LogisticsController contract used by Sprint 3 unit/contract tests.
 */
@RestController
@RequestMapping("/api/v1/logistics")
@ConditionalOnProperty(
        prefix = "sasms.features.logistics-api",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class LogisticsDispatchController {

    private final LogisticsDispatchService service;

    public LogisticsDispatchController(LogisticsDispatchService service) {
        this.service = service;
    }

    @GetMapping("/pending-orders")
    public PendingOrderListResponse listPendingOrders(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(defaultValue = "30") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        List<PendingDeliveryOrderResponse> items = service.listPendingOrders(
                TrustedActorAccess.actorId(authentication), storeId, limit, offset);
        return new PendingOrderListResponse(items, items.size());
    }

    @GetMapping("/technicians")
    public TechnicianListResponse listTechnicians(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            Authentication authentication) {
        List<TechnicianOptionResponse> items = service.listTechnicians(
                TrustedActorAccess.actorId(authentication), storeId);
        return new TechnicianListResponse(items, items.size());
    }

    @GetMapping("/deliveries")
    public DeliveryListResponse listDeliveries(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(required = false) String status,
            @RequestParam(name = "technician_id", required = false) UUID technicianId,
            @RequestParam(defaultValue = "30") int limit,
            @RequestParam(defaultValue = "0") int offset,
            Authentication authentication) {
        List<DeliverySummaryResponse> items = service.listDeliveries(
                TrustedActorAccess.actorId(authentication), storeId, status, technicianId, limit, offset);
        return new DeliveryListResponse(items, items.size());
    }

    @GetMapping("/deliveries/{deliveryId}/detail")
    public DeliveryDetailResponse getDeliveryDetail(
            @PathVariable UUID deliveryId,
            Authentication authentication) {
        return service.getDeliveryDetail(TrustedActorAccess.actorId(authentication), deliveryId);
    }

    public record PendingOrderListResponse(List<PendingDeliveryOrderResponse> items, int count) {
    }

    public record TechnicianListResponse(List<TechnicianOptionResponse> items, int count) {
    }

    public record DeliveryListResponse(List<DeliverySummaryResponse> items, int count) {
    }
}
