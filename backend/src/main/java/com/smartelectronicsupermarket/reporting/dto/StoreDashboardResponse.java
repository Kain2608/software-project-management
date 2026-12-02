package com.smartelectronicsupermarket.reporting.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonProperty;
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

    /**
     * MEASURED: 0 <= ACCEPTED <= SHOWN and SHOWN > 0, rate given. N/A_EVENT_STORE_UNAVAILABLE: the ledger (V010) is
     * missing or not granted. N/A_NO_SHOWN_EVENTS: no suggestion was shown in the range. N/A_INCONSISTENT_COUNTS:
     * ACCEPTED > SHOWN or a negative count; the ledger prevents this, so the rate is withheld rather than shown >100%.
     */
    public static String acceptanceState(Interactions interactions) {
        if (interactions == null || !"AVAILABLE".equals(interactions.state())
                || interactions.shown() == null || interactions.accepted() == null) {
            return "N/A_EVENT_STORE_UNAVAILABLE";
        }
        if (interactions.shown() < 0 || interactions.accepted() < 0 || interactions.accepted() > interactions.shown()) {
            return "N/A_INCONSISTENT_COUNTS";
        }
        return interactions.shown() == 0 ? "N/A_NO_SHOWN_EVENTS" : "MEASURED";
    }

    public static AiEffectiveness effectiveness(AiEffectivenessRecord a,BigDecimal grossPaidRevenue){
        AiEffectivenessRecord r=a==null?AiEffectivenessRecord.EMPTY:a;
        BigDecimal share=grossPaidRevenue!=null&&grossPaidRevenue.signum()>0
                ?r.attributedRevenue().multiply(BigDecimal.valueOf(100)).divide(grossPaidRevenue,2,RoundingMode.HALF_UP):null;
        return new AiEffectiveness(r.attributedItemCount()>0?"ATTRIBUTION_ESTIMATE":"NO_ATTRIBUTED_SALES",
                r.attributedOrderCount(),r.attributedItemCount(),r.attributedRevenue(),share,
                Map.of("LLM",r.llmItemCount(),"CACHE",r.cacheItemCount(),"RULE",r.ruleItemCount(),
                        "MOCK",r.mockItemCount()));
    }

    public static StoreDashboardResponse from(UUID store,Instant from,Instant to,StoreSummaryRecord s,
            List<ProductSalesRecord> p,AiEffectivenessRecord ai){
        return from(store,from,to,s,p,ai,null,null);
    }

    public static StoreDashboardResponse from(UUID store,Instant from,Instant to,StoreSummaryRecord s,
            List<ProductSalesRecord> p,AiEffectivenessRecord ai, RefundMetrics refund, List<InteractionMetrics> events) {
        Refunds refunds = refund == null ? new Refunds("UNAVAILABLE",null,null,null,null) :
                new Refunds("AVAILABLE",refund.confirmedAmount(),s.grossPaidRevenue().subtract(refund.confirmedAmount()),
                        refund.refundCount(),refund.exchangeCount());
        Interactions interactions = events == null ? new Interactions("UNAVAILABLE",null,null,Map.of()) :
                new Interactions("AVAILABLE", events.stream().mapToLong(InteractionMetrics::shown).sum(),
                        events.stream().mapToLong(InteractionMetrics::accepted).sum(),
                        events.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(InteractionMetrics::source,
                                row -> new SourceCount(row.shown(),row.accepted()))));
        String state = acceptanceState(interactions);
        BigDecimal rate = !"MEASURED".equals(state) ? null :
                BigDecimal.valueOf(interactions.accepted()).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(interactions.shown()),2,RoundingMode.HALF_UP);
        return new StoreDashboardResponse(store,from,to,Instant.now(),s.grossPaidRevenue(),s.paidOrderCount(),
                s.availableDeviceCount(),s.receivedMovementCount(),s.soldMovementCount(),s.returnedMovementCount(),
                rate,state,
                p.stream().map(x->new Product(x.productId(),x.sku(),x.name(),x.quantity(),x.amount())).toList(),
                effectiveness(ai,s.grossPaidRevenue()),refunds,interactions);
    }
}
