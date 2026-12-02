package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.order.domain.ownership.OrderReportRow;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.Writer;

/** Scoped operational reads over the Commerce order records. */
@Service
@Profile("commerce-api")
public class CommerceOrderReporting {
    private static final int BATCH_SIZE = 100;
    private final OrderOwnershipRepository ownership;

    CommerceOrderReporting(OrderOwnershipRepository ownership) {
        this.ownership = ownership;
    }

    @Transactional(readOnly = true)
    public Slice<OrderReportRow> search(Caller caller, TransactionScope scope, OrderReportFilter filter, long afterOrderId, int limit) {
        authorize(caller, scope, filter);
        if (afterOrderId < 0 || limit < 1 || limit > BATCH_SIZE) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return ownership.nextReportRows(scope, filter, afterOrderId, PageRequest.of(0, limit));
    }

    /** Streams committed rows from its own snapshot and reports the count after staging flushes. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public long writeCsv(Caller caller, TransactionScope scope, OrderReportFilter filter, Writer staging) throws IOException {
        authorize(caller, scope, filter);
        staging.write("orderNumber,status,channel,totalAmount,currency,createdAt\r\n");
        long cursor = 0;
        long count = 0;
        Slice<OrderReportRow> batch;
        do {
            batch = ownership.nextReportRows(scope, filter, cursor, PageRequest.of(0, BATCH_SIZE));
            for (OrderReportRow row : batch) {
                staging.write(String.join(",", cell(row.orderNumber()), cell(row.status()), cell(row.channel()),
                        row.totalAmount().toPlainString(), cell(row.currency()),
                        cell(row.createdAt() == null ? null : row.createdAt().toString())));
                staging.write("\r\n");
                cursor = row.id();
                count++;
            }
        } while (batch.hasNext());
        staging.flush();
        return count;
    }

    private static void authorize(Caller caller, TransactionScope scope, OrderReportFilter filter) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        if (filter == null || blank(filter.orderNumber()) || blank(filter.status())
                || (filter.customerId() != null && filter.customerId() <= 0)
                || (filter.createdFrom() != null && filter.createdBefore() != null
                        && !filter.createdFrom().isBefore(filter.createdBefore()))) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }

    private static boolean blank(String value) {
        return value != null && value.isBlank();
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
