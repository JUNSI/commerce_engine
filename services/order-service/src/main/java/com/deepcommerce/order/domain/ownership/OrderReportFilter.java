package com.deepcommerce.order.domain.ownership;

import java.time.Instant;

/** Optional exact filters within an independently authorized selling scope. */
public record OrderReportFilter(
        String orderNumber, String status, Long customerId, Instant createdFrom, Instant createdBefore) {
}
