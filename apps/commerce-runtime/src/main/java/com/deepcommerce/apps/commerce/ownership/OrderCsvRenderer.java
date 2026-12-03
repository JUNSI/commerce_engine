package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.order.domain.ownership.OrderReportFilter.Column;
import com.deepcommerce.order.domain.ownership.OrderReportRow;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.Writer;
import java.util.stream.Collectors;

/** Renders orders for scope already verified by an API or a persisted worker claim. */
@Service
class OrderCsvRenderer {
    private static final int BATCH_SIZE = 100;
    private final OrderOwnershipRepository ownership;

    OrderCsvRenderer(OrderOwnershipRepository ownership) {
        this.ownership = ownership;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public long write(TransactionScope scope, OrderReportFilter filter, Writer staging) throws IOException {
        staging.write(filter.columns().stream().map(Column::heading).collect(Collectors.joining(",")));
        staging.write("\r\n");
        long cursor = 0;
        long count = 0;
        Slice<OrderReportRow> batch;
        do {
            batch = ownership.nextReportRows(scope, filter, cursor, PageRequest.of(0, BATCH_SIZE));
            for (OrderReportRow row : batch) {
                staging.write(filter.columns().stream().map(column -> cell(row, column)).collect(Collectors.joining(",")));
                staging.write("\r\n");
                cursor = row.id();
                count++;
            }
        } while (batch.hasNext());
        staging.flush();
        return count;
    }

    private static String cell(OrderReportRow row, Column column) {
        return switch (column) {
            case ORDER_NUMBER -> cell(row.orderNumber());
            case STATUS -> cell(row.status());
            case CHANNEL -> cell(row.channel());
            case TOTAL_AMOUNT -> row.totalAmount().toPlainString();
            case CURRENCY -> cell(row.currency());
            case CREATED_AT -> cell(row.createdAt() == null ? null : row.createdAt().toString());
        };
    }

    private static String cell(String value) {
        if (value == null) {
            return "";
        }
        String stripped = value.stripLeading();
        if ((!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0)
                || (!value.isEmpty() && "\t\r\n".indexOf(value.charAt(0)) >= 0)) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
