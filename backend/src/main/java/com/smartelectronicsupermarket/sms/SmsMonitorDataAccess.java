package com.smartelectronicsupermarket.sms;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsOutboxItemResponse;

public interface SmsMonitorDataAccess {

    boolean hasAnySmsViewPermission(UUID actorId);

    Optional<SmsEventContext> findSmsEventContext(UUID eventId);

    List<SmsOutboxItemResponse> listSmsEvents(UUID actorId, UUID storeId, String status, int limit);

    Optional<SmsOutboxItemResponse> findSmsEventById(UUID actorId, UUID eventId);

    void requeueFailedSms(UUID eventId, UUID actorId);

    record SmsEventContext(UUID eventId, String eventType, UUID storeId, String requiredPermission) {
    }
}
