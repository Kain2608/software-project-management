package com.smartelectronicsupermarket.reporting.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.smartelectronicsupermarket.reporting.data.AiAcceptanceRecord;
import com.smartelectronicsupermarket.reporting.data.AiEffectivenessRecord;
import com.smartelectronicsupermarket.reporting.data.RefundMetrics;
import com.smartelectronicsupermarket.reporting.data.InteractionMetrics;
import com.smartelectronicsupermarket.reporting.data.ProductSalesRecord;
import com.smartelectronicsupermarket.reporting.data.StoreSummaryRecord;

public record StoreDashboardResponse(@JsonProperty("store_id") UUID storeId,Instant from,Instant to,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("gross_paid_revenue") BigDecimal grossPaidRevenue,
        @JsonProperty("paid_order_count") long paidOrderCount,
        @JsonProperty("available_device_count") long availableDeviceCount,
        @JsonProperty("received_movement_count") long receivedMovementCount,
        @JsonProperty("sold_movement_count") long soldMovementCount,
        @JsonProperty("returned_movement_count") long returnedMovementCount,
        @JsonProperty("ai_acceptance_rate") BigDecimal aiAcceptanceRate,
        @JsonProperty("ai_acceptance_state") String aiAcceptanceState,
        @JsonProperty("top_products") List<Product> topProducts,
        @JsonProperty("ai_effectiveness") AiEffectiveness aiEffectiveness,
        @JsonProperty("refunds") Refunds refunds,
        @JsonProperty("ai_interactions") Interactions interactions) {
    public StoreDashboardResponse(UUID store, Instant from, Instant to, Instant generated, BigDecimal gross,
            long paid, long available, long received, long sold, long returned, BigDecimal rate, String state,
            List<Product> products, AiEffectiveness effectiveness) {
        this(store,from,to,generated,gross,paid,available,received,sold,returned,rate,state,products,effectiveness,
                new Refunds("UNAVAILABLE",null,null,null,null),new Interactions("UNAVAILABLE",null,null,Map.of()));
    }

    public record Refunds(String state, @JsonProperty("confirmed_amount") BigDecimal confirmedAmount,
            @JsonProperty("net_revenue") BigDecimal netRevenue, @JsonProperty("refund_count") Long refundCount,
            @JsonProperty("exchange_count") Long exchangeCount) {}

    public record SourceCount(long shown, long accepted) {}
    public record Interactions(String state, Long shown, Long accepted,
            @JsonProperty("source_breakdown") Map<String,SourceCount> sourceBreakdown) {}
    public record Product(@JsonProperty("product_id") UUID productId,String sku,String name,long quantity,BigDecimal amount){}

    /**
     * state: ATTRIBUTION_ESTIMATE (there are matching sales), NO_ATTRIBUTED_SALES (none in range).
     * revenue_share_percent is null (shown as N/A) when gross revenue is zero, never a division by zero (AC-15-3).
     */
    public record AiEffectiveness(String state,
            @JsonProperty("attributed_order_count") long attributedOrderCount,
            @JsonProperty("attributed_item_count") long attributedItemCount,
            @JsonProperty("attributed_revenue") BigDecimal attributedRevenue,
            @JsonProperty("revenue_share_percent") BigDecimal revenueSharePercent,
            @JsonProperty("source_breakdown") Map<String,Long> sourceBreakdown){}

    public static AiEffectiveness effectiveness(AiEffectivenessRecord a,BigDecimal grossPaidRevenue){
        AiEffectivenessRecord r=a==null?AiEffectivenessRecord.EMPTY:a;
        BigDecimal share=grossPaidRevenue!=null&&grossPaidRevenue.signum()>0
                ?r.attributedRevenue().multiply(BigDecimal.valueOf(100)).divide(grossPaidRevenue,2,RoundingMode.HALF_UP):null;
        return new AiEffectiveness(r.attributedItemCount()>0?"ATTRIBUTION_ESTIMATE":"NO_ATTRIBUTED_SALES",
                r.attributedOrderCount(),r.attributedItemCount(),r.attributedRevenue(),share,
                Map.of("LLM",r.llmItemCount(),"CACHE",r.cacheItemCount(),"RULE",r.ruleItemCount(),
                        "MOCK",r.mockItemCount()));
    }

    /** Percent of SHOWN suggestions that were ACCEPTED; null (N/A) when nothing was shown, never a division by zero. */
    public static BigDecimal acceptanceRate(AiAcceptanceRecord a){
        AiAcceptanceRecord r=a==null?AiAcceptanceRecord.EMPTY:a;
        return r.shownCount()>0
                ?BigDecimal.valueOf(r.acceptedCount()).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(r.shownCount()),2,RoundingMode.HALF_UP)
                :null;
    }

    /** MEASURED, N/A_NO_ACCEPTANCE_EVENTS (nothing shown in range) or N/A_EVENT_STORE_UNAVAILABLE (V009 missing). */
    public static String acceptanceState(AiAcceptanceRecord a){
        if(a==null) return "N/A_EVENT_STORE_UNAVAILABLE";
        return acceptanceRate(a)==null?"N/A_NO_ACCEPTANCE_EVENTS":"MEASURED";
    }

    public static StoreDashboardResponse from(UUID store,Instant from,Instant to,StoreSummaryRecord s,
            List<ProductSalesRecord> p,AiEffectivenessRecord ai,AiAcceptanceRecord acceptance){
        BigDecimal rate=acceptanceRate(acceptance);
        return new StoreDashboardResponse(store,from,to,Instant.now(),s.grossPaidRevenue(),s.paidOrderCount(),
                s.availableDeviceCount(),s.receivedMovementCount(),s.soldMovementCount(),s.returnedMovementCount(),
                rate,acceptanceState(acceptance),
                p.stream().map(x->new Product(x.productId(),x.sku(),x.name(),x.quantity(),x.amount())).toList(),
                effectiveness(ai,s.grossPaidRevenue()));
    }
}
