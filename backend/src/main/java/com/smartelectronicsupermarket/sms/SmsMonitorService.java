package com.smartelectronicsupermarket.sms;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.sms.SmsMonitorDataAccess.SmsEventContext;
import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsOutboxItemResponse;
import com.smartelectronicsupermarket.sms.SmsMonitorResponse.SmsRequeueResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SmsMonitorService {

    private static final int MAX_LIMIT = 100;
    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "QUEUED", "PROCESSING", "ACCEPTED", "FAILED", "UNKNOWN", "MOCK_ACCEPTED");

    private final SmsMonitorDataAccess dataAccess;
    private final PermissionChecker permissionChecker;
    private final SmsProperties smsProperties;

    @Autowired
    public SmsMonitorService(
            SmsMonitorDataAccess dataAccess,
            PermissionChecker permissionChecker,
            @Autowired(required = false) SmsProperties smsProperties) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
        this.smsProperties = smsProperties;
    }

    public SmsMonitorResponse listSmsEvents(UUID actorId, UUID storeId, String status, int limit) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        boolean allowed;
        if (storeId != null) {
            allowed = permissionChecker.hasPermission(actorId, "warranty.manage", storeId)
                    || permissionChecker.hasPermission(actorId, "logistics.manage", storeId);
        } else {
            allowed = dataAccess.hasAnySmsViewPermission(actorId);
        }
        if (!allowed) {
            throw new AccessDeniedException("warranty.manage or logistics.manage permission is required");
        }
        String normalizedStatus = normalizeStatus(status);
        List<SmsOutboxItemResponse> items = dataAccess.listSmsEvents(actorId, storeId, normalizedStatus, limit);

        SmsProperties.Mode mode = smsProperties == null ? SmsProperties.Mode.DISABLED : smsProperties.mode();
        boolean providerConfigured = mode == SmsProperties.Mode.HTTP;
        String notice = switch (mode) {
            case DISABLED -> "Dịch vụ gửi SMS ra ngoài đang tắt (DISABLED) — bản ghi chỉ lưu hàng đợi nội bộ.";
            case MOCK -> "Chế độ mô phỏng (MOCK) — tin nhắn được đánh dấu mô phỏng, không gửi tới nhà mạng thật.";
            case HTTP -> "Đang kết nối cổng SMS HTTP theo cấu hình máy chủ (ACCEPTED chỉ là đã tiếp nhận gửi).";
        };
        return new SmsMonitorResponse(mode.name(), providerConfigured, notice, items, items.size());
    }

    @Transactional
    public SmsRequeueResponse requeue(UUID actorId, UUID eventId) {
        if (actorId == null || eventId == null) {
            throw new IllegalArgumentException("actorId and eventId are required");
        }
        SmsEventContext context = dataAccess.findSmsEventContext(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("SMS outbox event was not found"));
        if (context.storeId() == null || context.requiredPermission() == null
                || !permissionChecker.hasPermission(actorId, context.requiredPermission(), context.storeId())) {
            throw new AccessDeniedException("Missing required permission to requeue this SMS notification");
        }
        try {
            dataAccess.requeueFailedSms(eventId, actorId);
        } catch (DataAccessException exception) {
            if ("23514".equals(findSqlState(exception))) {
                throw new PosOrderValidationException(
                        "Chỉ có thể gửi lại thông báo ở trạng thái FAILED và chưa vượt quá 3 lần thử.",
                        "event_id");
            }
            throw exception;
        }
        SmsOutboxItemResponse updated = dataAccess.findSmsEventById(actorId, eventId)
                .orElseThrow(() -> new IllegalStateException("Requeued SMS event could not be reloaded"));
        return new SmsRequeueResponse(
                eventId,
                updated.notificationStatus(),
                updated.attempts(),
                "Đã đưa thông báo vào hàng đợi gửi lại.");
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.strip().toUpperCase(Locale.ROOT);
        if (!ALLOWED_STATUSES.contains(normalized)) {
            throw new PosOrderValidationException("Unsupported notification status filter", "status");
        }
        return normalized;
    }

    private static String findSqlState(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
            current = current.getCause();
        }
        return "";
    }
}
