package com.deepcommerce.order.domain.ownership;

import java.time.Instant;
import java.util.List;

/** Optional exact filters within an independently authorized selling scope. */
public record OrderReportFilter(
        String orderNumber, String status, Long customerId, Instant createdFrom, Instant createdBefore,
        List<Column> columns) {
    public enum Column {
        ORDER_NUMBER("orderNumber"), STATUS("status"), CHANNEL("channel"),
        TOTAL_AMOUNT("totalAmount"), CURRENCY("currency"), CREATED_AT("createdAt");

        private final String heading;

        Column(String heading) { this.heading = heading; }

        public String heading() { return heading; }
    }

    public static final List<Column> DEFAULT_COLUMNS = List.of(Column.values());

    public OrderReportFilter {
        columns = columns == null ? DEFAULT_COLUMNS : List.copyOf(columns);
    }

    public OrderReportFilter(String orderNumber, String status, Long customerId, Instant createdFrom, Instant createdBefore) {
        this(orderNumber, status, customerId, createdFrom, createdBefore, DEFAULT_COLUMNS);
    }
}
