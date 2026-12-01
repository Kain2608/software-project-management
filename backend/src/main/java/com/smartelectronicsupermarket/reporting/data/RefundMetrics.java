package com.smartelectronicsupermarket.reporting.data;

import java.math.BigDecimal;

public record RefundMetrics(BigDecimal confirmedAmount, long refundCount, long exchangeCount) {}
