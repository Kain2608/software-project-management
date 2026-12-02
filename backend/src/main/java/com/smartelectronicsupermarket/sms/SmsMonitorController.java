package com.smartelectronicsupermarket.sms;

import java.util.UUID;

import com.smartelectronicsupermarket.common.web.TrustedActorAccess;
import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsRequeueResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications/sms")
@ConditionalOnProperty(
        prefix = "sasms.features.sms-outbox-api",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class SmsMonitorController {

    private final SmsMonitorService service;

    public SmsMonitorController(SmsMonitorService service) {
        this.service = service;
    }

    @GetMapping
    public SmsMonitorResponse list(
            @RequestParam(name = "store_id", required = false) UUID storeId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") int limit,
            Authentication authentication) {
        return service.listSmsEvents(TrustedActorAccess.actorId(authentication), storeId, status, limit);
    }

    @PostMapping("/{eventId}/requeue")
    public SmsRequeueResponse requeue(
            @PathVariable UUID eventId,
            Authentication authentication) {
        return service.requeue(TrustedActorAccess.actorId(authentication), eventId);
    }
}
