package com.deepcommerce.apps.commerce.acceptance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Snapshot of a quote at the time of checkout.
 */
public record QuoteSnapshot(
    String quoteId,
    String currency,
    BigDecimal totalAmount,
    BigDecimal taxAmount,
    BigDecimal shippingAmount,
    List<QuoteSnapshot.Line> lines,
    Instant createdAt
) {
    public record Line(
        String sku,
        String name,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
    ) {}
}
