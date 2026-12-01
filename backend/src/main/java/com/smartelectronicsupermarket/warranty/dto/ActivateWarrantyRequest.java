package com.smartelectronicsupermarket.warranty.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ActivateWarrantyRequest(@JsonProperty("device_id") UUID deviceId) {

    public record WarrantyRecordResponse(
            @JsonProperty("warranty_id") UUID warrantyId,
            @JsonProperty("device_id") UUID deviceId,
            @JsonProperty("masked_serial") String maskedSerial,
            String sku,
            @JsonProperty("product_name") String productName,
            @JsonProperty("product_catalog_warranty_months") int productCatalogWarrantyMonths,
            @JsonProperty("policy_code") String policyCode,
            @JsonProperty("policy_duration_months") int policyDurationMonths,
            @JsonProperty("customer_id") UUID customerId,
            @JsonProperty("customer_name") String customerName,
            @JsonProperty("masked_customer_phone") String maskedCustomerPhone,
            @JsonProperty("starts_on") LocalDate startsOn,
            @JsonProperty("ends_on") LocalDate endsOn,
            String status,
            @JsonProperty("activation_basis") String activationBasis,
            @JsonProperty("activated_at") Instant activatedAt,
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("order_code") String orderCode,
            @JsonProperty("store_id") UUID storeId,
            @JsonProperty("sms_status") String smsStatus,
            @JsonProperty("policy_mismatch_note") String policyMismatchNote) {
    }

    public record WarrantyEligibilityResponse(
            @JsonProperty("device_id") UUID deviceId,
            @JsonProperty("masked_serial") String maskedSerial,
            @JsonProperty("product_id") UUID productId,
            String sku,
            @JsonProperty("product_name") String productName,
            @JsonProperty("product_catalog_warranty_months") int productCatalogWarrantyMonths,
            @JsonProperty("store_id") UUID storeId,
            @JsonProperty("sold_order_id") UUID soldOrderId,
            @JsonProperty("order_code") String orderCode,
            @JsonProperty("sold_at") Instant soldAt,
            @JsonProperty("order_status") String orderStatus,
            @JsonProperty("order_channel") String orderChannel,
            @JsonProperty("customer_id") UUID customerId,
            @JsonProperty("customer_name") String customerName,
            @JsonProperty("requires_installation") boolean requiresInstallation,
            @JsonProperty("delivery_status") String deliveryStatus,
            @JsonProperty("assignment_status") String assignmentStatus,
            @JsonProperty("installation_completed_at") Instant installationCompletedAt,
            @JsonProperty("existing_warranty_id") UUID existingWarrantyId,
            @JsonProperty("existing_warranty_status") String existingWarrantyStatus,
            @JsonProperty("eligible_for_activation") boolean eligibleForActivation,
            List<String> blockers,
            @JsonProperty("policy_mismatch_note") String policyMismatchNote) {
    }

    public record WarrantyClaimSummary(
            UUID id,
            String code,
            @JsonProperty("warranty_id") UUID warrantyId,
            @JsonProperty("device_sku") String deviceSku,
            @JsonProperty("masked_serial") String maskedSerial,
            String status,
            String description,
            @JsonProperty("opened_at") Instant openedAt,
            @JsonProperty("resolved_at") Instant resolvedAt) {
    }

    public record WarrantyPolicySummary(
            UUID id,
            String code,
            String name,
            @JsonProperty("duration_months") int durationMonths,
            String terms) {
    }

    public record WarrantyOverviewResponse(
            List<WarrantyRecordResponse> warranties,
            @JsonProperty("sold_devices") List<WarrantyEligibilityResponse> soldDevices,
            List<WarrantyClaimSummary> claims,
            List<WarrantyPolicySummary> policies) {
    }

    public record ActivateWarrantyResponse(
            @JsonProperty("warranty_id") UUID warrantyId,
            @JsonProperty("idempotent_existing") boolean idempotentExisting,
            WarrantyRecordResponse warranty,
            String message) {
    }
}
