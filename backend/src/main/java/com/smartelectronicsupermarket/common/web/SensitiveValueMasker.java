package com.smartelectronicsupermarket.common.web;

/**
 * Shared PII and hardware identifier masking helpers for response serialization.
 * Never logs or returns full phone numbers when only last digits are needed.
 */
public final class SensitiveValueMasker {

    private SensitiveValueMasker() {
    }

    public static String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        int visibleDigits = Math.min(3, trimmed.length());
        return "****" + trimmed.substring(trimmed.length() - visibleDigits);
    }

    public static String maskSerial(String serial) {
        if (serial == null) {
            return null;
        }
        String trimmed = serial.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "***-" + trimmed.substring(trimmed.length() - 4);
    }

    public static String maskImei(String imei) {
        if (imei == null) {
            return null;
        }
        String trimmed = imei.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "***********" + trimmed.substring(trimmed.length() - 4);
    }
}
