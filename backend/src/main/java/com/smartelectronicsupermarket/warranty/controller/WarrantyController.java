package com.smartelectronicsupermarket.warranty.controller;

import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.ActivateWarrantyResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyOverviewResponse;
import com.smartelectronicsupermarket.warranty.service.WarrantyService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/warranties")
@ConditionalOnProperty(
        prefix = "sasms.features.warranty-api",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class WarrantyController {

    private final WarrantyService service;

    public WarrantyController(WarrantyService service) {
        this.service = service;
    }

    @GetMapping
    public WarrantyOverviewResponse overview(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "50") int limit,
            Authentication authentication) {
        return service.getOverview(TrustedActorAccess.actorId(authentication), storeId, query, limit);
    }

    @PostMapping("/activate")
    public ResponseEntity<ActivateWarrantyResponse> activate(
            @RequestBody(required = false) ActivateWarrantyRequest request,
            Authentication authentication) {
        UUID deviceId = request == null ? null : request.deviceId();
        ActivateWarrantyResponse response = service.activateWarranty(
                TrustedActorAccess.actorId(authentication), deviceId);
        return ResponseEntity.ok(response);
    }
}
