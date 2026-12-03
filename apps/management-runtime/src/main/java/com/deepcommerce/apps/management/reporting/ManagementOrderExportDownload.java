package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;

/** Management-side delegation for export file access. */
@Service
public class ManagementOrderExportDownload {
    private static final String REPORT_EXPORT = "dc:report:export";

    @FunctionalInterface
    public interface Destination {
        /** Start delivery with the sealed byte count. The caller owns the returned stream. */
        OutputStream open(long bytes) throws IOException;
    }

    private final ManagementOrderExportAccess access;
    private final CommerceOrderExportClient commerce;

    ManagementOrderExportDownload(ManagementOrderExportAccess access, CommerceOrderExportClient commerce) {
        this.access = access;
        this.commerce = commerce;
    }

    public void stream(String authorization, TransactionScope scope, long id, Destination destination) throws IOException {
        access.authorize(authorization, scope, REPORT_EXPORT);
        streamJob(scope, id, destination);
    }

    public void stream(String authorization, long id, Destination destination) throws IOException {
        streamJob(access.requireActiveScope(authorization, REPORT_EXPORT), id, destination);
    }

    void streamByNumber(String authorization, String jobNumber, Destination destination) throws IOException {
        commerce.downloadByNumber(access.requireActiveScope(authorization, REPORT_EXPORT), jobNumber, destination);
    }

    long sizeByNumber(String authorization, String jobNumber) {
        return commerce.downloadSizeByNumber(access.requireActiveScope(authorization, REPORT_EXPORT), jobNumber);
    }

    private void streamJob(TransactionScope scope, long id, Destination destination) throws IOException {
        if (id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        commerce.download(scope, id, destination);
    }
}
