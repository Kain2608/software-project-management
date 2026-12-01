package com.smartelectronicsupermarket.warranty.service;

import java.sql.SQLException;
import java.util.UUID;

import com.smartelectronicsupermarket.common.web.ResourceNotFoundException;
import com.smartelectronicsupermarket.pos.order.service.PosOrderValidationException;
import com.smartelectronicsupermarket.security.authorization.PermissionChecker;
import com.smartelectronicsupermarket.warranty.data.WarrantyDataAccess;
import com.smartelectronicsupermarket.warranty.data.WarrantyDataAccess.DeviceWarrantyScope;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.ActivateWarrantyResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyOverviewResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyRecordResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WarrantyService {

    private static final int MAX_LIMIT = 100;

    private final WarrantyDataAccess dataAccess;
    private final PermissionChecker permissionChecker;

    public WarrantyService(WarrantyDataAccess dataAccess, PermissionChecker permissionChecker) {
        this.dataAccess = dataAccess;
        this.permissionChecker = permissionChecker;
    }

    public WarrantyOverviewResponse getOverview(UUID actorId, UUID storeId, String query, int limit) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }
        boolean allowed = storeId != null
                ? permissionChecker.hasPermission(actorId, "warranty.manage", storeId)
                : dataAccess.hasAnyStoreWarrantyManage(actorId);
        if (!allowed) {
            throw new AccessDeniedException("warranty.manage permission is required");
        }
        String normalizedQuery = normalizeQuery(query);
        return new WarrantyOverviewResponse(
                dataAccess.listWarranties(actorId, storeId, normalizedQuery, limit),
                dataAccess.listSoldDevices(actorId, storeId, normalizedQuery, limit),
                dataAccess.listClaims(actorId, storeId, limit),
                dataAccess.listPolicies());
    }

    @Transactional
    public ActivateWarrantyResponse activateWarranty(UUID actorId, UUID deviceId) {
        if (actorId == null) {
            throw new IllegalArgumentException("actorId is required");
        }
        if (deviceId == null) {
            throw new PosOrderValidationException("device_id is required", "device_id");
        }
        DeviceWarrantyScope scope = dataAccess.findDeviceScope(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device was not found"));
        if (scope.soldOrderId() == null || scope.storeId() == null) {
            throw new PosOrderValidationException("Device has no paid sale order for warranty activation", "device_id");
        }
        if (!permissionChecker.hasPermission(actorId, "warranty.manage", scope.storeId())) {
            throw new AccessDeniedException("warranty.manage permission is required for device store");
        }

        boolean existedBefore = dataAccess.findExistingWarrantyId(deviceId).isPresent();
        UUID warrantyId;
        try {
            warrantyId = dataAccess.activateWarranty(deviceId, actorId);
        } catch (DataAccessException exception) {
            if ("23514".equals(findSqlState(exception))) {
                throw new PosOrderValidationException(
                        "Thiết bị chưa đủ điều kiện kích hoạt bảo hành (yêu cầu đơn đã thanh toán, có thông tin khách hàng và hoàn tất lắp đặt nếu có).",
                        "device_id");
            }
            throw exception;
        }

        if (warrantyId == null) {
            throw new PosOrderValidationException("WARRANTY_POLICY_MISMATCH: SKU duration differs from WAR-12",
                    "device_id");
        }
        WarrantyRecordResponse warranty = dataAccess.findWarrantyById(warrantyId)
                .orElseThrow(() -> new IllegalStateException("Activated warranty could not be loaded"));

        String message = existedBefore
                ? "Thiết bị đã được kích hoạt bảo hành trước đó; giữ nguyên hồ sơ hiện có."
                : "Đã kích hoạt bảo hành thành công theo chính sách chuẩn hiện hành.";
        return new ActivateWarrantyResponse(warrantyId, existedBefore, warranty, message);
    }

    private static String normalizeQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 80) {
            throw new PosOrderValidationException("Search query cannot exceed 80 characters", "query");
        }
        return trimmed;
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
