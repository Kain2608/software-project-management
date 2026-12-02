package com.smartelectronicsupermarket.warranty.data;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyClaimSummary;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyEligibilityResponse;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyPolicySummary;
import com.smartelectronicsupermarket.warranty.dto.ActivateWarrantyRequest.WarrantyRecordResponse;

public interface WarrantyDataAccess {

    boolean hasAnyStoreWarrantyManage(UUID actorId);

    Optional<DeviceWarrantyScope> findDeviceScope(UUID deviceId);

    Optional<UUID> findExistingWarrantyId(UUID deviceId);

    UUID activateWarranty(UUID deviceId, UUID actorId);

    Optional<WarrantyRecordResponse> findWarrantyById(UUID warrantyId);

    List<WarrantyRecordResponse> listWarranties(UUID actorId, UUID storeId, String query, int limit);

    List<WarrantyEligibilityResponse> listSoldDevices(UUID actorId, UUID storeId, String query, int limit);

    List<WarrantyClaimSummary> listClaims(UUID actorId, UUID storeId, int limit);

    List<WarrantyPolicySummary> listPolicies();

    record DeviceWarrantyScope(UUID deviceId, UUID soldOrderId, UUID storeId) {
    }
}
