package com.smartelectronicsupermarket.ai.data;

import java.util.List;
import java.util.UUID;

/** BUG-D73-01 / BR-10: persists POS telemetry (SHOWN / ACCEPTED) for AI suggestions, one row per product. */
public interface AiEventRecorder {

    /** eventType: SHOWN or ACCEPTED. source is the table value: LLM, CACHE or RULE. */
    record Row(String eventType, UUID storeId, UUID warehouseId, UUID productId, String source, UUID actorId) {
    }

    /** Writes all rows or throws; callers report RECORDED only after this returns. */
    void record(List<Row> rows);
}
