package com.smartelectronicsupermarket.reporting.data;

/**
 * BUG-D73-01: POS telemetry counts for one store and created_at half-open range. Each row is one suggested product
 * that was displayed (SHOWN) or added by the cashier (ACCEPTED).
 */
public record AiAcceptanceRecord(long shownCount, long acceptedCount) {
    public static final AiAcceptanceRecord EMPTY = new AiAcceptanceRecord(0, 0);
}
