package com.smartelectronicsupermarket.online.controller;

import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.online.dto.AssistedOnlineOrderResponse;
import com.smartelectronicsupermarket.online.dto.CreateAssistedOnlineOrderRequest;
import com.smartelectronicsupermarket.online.service.OnlineAssistedOrderService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/online/assisted-orders")
@ConditionalOnProperty(
        prefix = "sasms.features.online-order-api",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class OnlineAssistedOrderController {

    private final OnlineAssistedOrderService service;

    public OnlineAssistedOrderController(OnlineAssistedOrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AssistedOnlineOrderResponse> createAssistedOnlineOrder(
            @RequestBody CreateAssistedOnlineOrderRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestHeader(name = "X-Idempotency-Key", required = false) String xIdempotencyKeyHeader,
            Authentication authentication) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }

        Object effectiveKey = request.idempotencyKey();
        if (xIdempotencyKeyHeader != null) {
            effectiveKey = xIdempotencyKeyHeader;
        }
        if (idempotencyKeyHeader != null) {
            effectiveKey = idempotencyKeyHeader;
        }

        CreateAssistedOnlineOrderRequest effectiveRequest = new CreateAssistedOnlineOrderRequest(
                request.storeId(),
                request.warehouseId(),
                request.customerId(),
                effectiveKey,
                request.items());

        UUID actorId = TrustedActorAccess.actorId(authentication);
        AssistedOnlineOrderResponse response = service.createAndReserveAssistedOrder(effectiveRequest, actorId);
        if (response.replayed()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
