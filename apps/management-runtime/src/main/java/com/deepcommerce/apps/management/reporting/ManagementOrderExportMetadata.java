package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.stereotype.Service;

import java.util.List;

/** Authorizes each Management request before delegating to the Commerce owner. */
@Service
public class ManagementOrderExportMetadata {
    private static final String REPORT_VIEW = "dc:report:view";

    public record Job(long id, String state, Integer rowCount, String jobNumber) {}
    public record Jobs(List<Job> data, int page, int size, long totalElements, long totalPages) {}

    private final ManagementOrderExportAccess access;
    private final CommerceOrderExportClient commerce;

    ManagementOrderExportMetadata(ManagementOrderExportAccess access, CommerceOrderExportClient commerce) {
        this.access = access;
        this.commerce = commerce;
    }

    public Jobs list(String authorization, TransactionScope scope, int page, int size) {
        access.authorize(authorization, scope, REPORT_VIEW);
        return readPage(scope, page, size);
    }

    public Jobs list(String authorization, int page, int size) {
        return readPage(access.requireActiveScope(authorization, REPORT_VIEW), page, size);
    }

    private Jobs readPage(TransactionScope scope, int page, int size) {
        if (page < 0 || size < 1 || size > 200) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return commerce.list(scope, page, size);
    }

    public Job detail(String authorization, TransactionScope scope, long id) {
        access.authorize(authorization, scope, REPORT_VIEW);
        return readJob(scope, id);
    }

    public Job detail(String authorization, long id) {
        return readJob(access.requireActiveScope(authorization, REPORT_VIEW), id);
    }

    private Job readJob(TransactionScope scope, long id) {
        if (id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return commerce.detail(scope, id);
    }

}
