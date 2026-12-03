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
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.Writer;
import java.util.HashSet;

/** Scoped operational reads over the Commerce order records. */
@Service
@Profile("commerce-api")
public class CommerceOrderReporting {
    private static final int BATCH_SIZE = 100;
    private final OrderOwnershipRepository ownership;

    private final OrderCsvRenderer csv;

    CommerceOrderReporting(OrderOwnershipRepository ownership, OrderCsvRenderer csv) {
        this.ownership = ownership;
        this.csv = csv;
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
    public long writeCsv(Caller caller, TransactionScope scope, OrderReportFilter filter, Writer staging) throws IOException {
        authorize(caller, scope, filter);
        return csv.write(scope, filter, staging);
    }

    static void authorize(Caller caller, TransactionScope scope, OrderReportFilter filter) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        if (filter == null || blank(filter.orderNumber()) || blank(filter.status())
                || filter.columns().isEmpty() || new HashSet<>(filter.columns()).size() != filter.columns().size()
                || (filter.customerId() != null && filter.customerId() <= 0)
                || (filter.createdFrom() != null && filter.createdBefore() != null
                        && !filter.createdFrom().isBefore(filter.createdBefore()))) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }

    private static boolean blank(String value) {
        return value != null && value.isBlank();
    }

}
