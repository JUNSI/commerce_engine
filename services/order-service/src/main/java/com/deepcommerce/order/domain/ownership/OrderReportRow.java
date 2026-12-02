package com.deepcommerce.order.domain.ownership;

import java.math.BigDecimal;
import java.time.Instant;

/** Order facts required by the scoped search and export. */
public record OrderReportRow(
        long id, String orderNumber, String status, String channel, BigDecimal totalAmount, String currency, Instant createdAt) {
}
