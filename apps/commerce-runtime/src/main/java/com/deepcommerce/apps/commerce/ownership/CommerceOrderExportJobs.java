package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HexFormat;
import java.util.Objects;

/** Application entry points for authorized order CSV job admission and download. */
@Service
@Profile("commerce-api")
public class CommerceOrderExportJobs {
    public record Status(long id, String state, Integer rowCount, String jobNumber, boolean downloadable) {}

    private final OrderExportJobStore jobs;
    private final ObjectProvider<OrderExportArtifacts> artifacts;
    private final ScopedCommandReceipts receipts;

    CommerceOrderExportJobs(OrderExportJobStore jobs, ObjectProvider<OrderExportArtifacts> artifacts,
            ScopedCommandReceipts receipts) {
        this.jobs = jobs;
        this.artifacts = artifacts;
        this.receipts = receipts;
    }

    public long submit(Caller caller, TransactionScope scope, OrderReportFilter filter) {
        CommerceOrderReporting.authorize(caller, scope, filter);
        requireStorage();
        return jobs.submit(scope, filter);
    }

    /** Admission for a caller whose export permission and requested scope have been verified. */
    public long submitIdempotently(Caller caller, TransactionScope scope, OrderReportFilter filter, String key) {
        CommerceOrderReporting.authorize(caller, scope, filter);
        var digest = ScopedCommandReceipts.digest("order-csv-export-v1", scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value(), filter.orderNumber(), filter.status(),
                Objects.toString(filter.customerId(), null), Objects.toString(filter.createdFrom(), null),
                Objects.toString(filter.createdBefore(), null));
        if (!OrderReportFilter.DEFAULT_COLUMNS.equals(filter.columns())) {
            digest = ScopedCommandReceipts.digest("order-export-columns-v1", HexFormat.of().formatHex(digest), filter.columns().toString());
        }
        return receipts.execute(caller, scope, ScopedCommandReceipts.Command.ORDER_EXPORT_SUBMIT, key, digest,
                () -> {
                    requireStorage();
                    return jobs.submit(scope, filter);
                });
    }

    public Status status(Caller caller, TransactionScope scope, long id) {
        return status(authorizedJob(caller, scope, id));
    }

    Status statusByNumber(Caller caller, TransactionScope scope, String jobNumber) {
        return status(authorizedJobByNumber(caller, scope, jobNumber));
    }

    /** Pages only the jobs in one trusted seller scope, in descending admission order. */
    public Page<Status> list(Caller caller, TransactionScope scope, int page, int size) {
        return list(caller, scope, page, size, Sort.unsorted());
    }

    Page<Status> list(Caller caller, TransactionScope scope, int page, int size, Sort sort) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        if (page < 0 || size < 1 || size > 200) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return jobs.list(scope, PageRequest.of(page, size, sort)).map(CommerceOrderExportJobs::status);
    }

    public void download(Caller caller, TransactionScope scope, long id, OutputStream target) throws IOException {
        try (var download = openDownload(caller, scope, id)) {
            download.contents().transferTo(target);
        }
    }

    OrderExportArtifacts.Download openDownload(Caller caller, TransactionScope scope, long id) throws IOException {
        return openCompleted(authorizedJob(caller, scope, id));
    }

    OrderExportArtifacts.Download openDownloadByNumber(Caller caller, TransactionScope scope, String jobNumber) throws IOException {
        return openCompleted(authorizedJobByNumber(caller, scope, jobNumber));
    }

    private OrderExportArtifacts.Download openCompleted(OrderExportJobStore.Job job) throws IOException {
        if (!downloadable(job)) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        return requireStorage().open(job.artifact());
    }

    private OrderExportJobStore.Job authorizedJob(Caller caller, TransactionScope scope, long id) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return jobs.find(scope, id).orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    private OrderExportJobStore.Job authorizedJobByNumber(Caller caller, TransactionScope scope, String jobNumber) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return jobs.findByNumber(scope, jobNumber).orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    private static Status status(OrderExportJobStore.Job job) {
        return new Status(job.id(), job.status(), job.rowCount(), job.jobNumber(), downloadable(job));
    }

    private static boolean downloadable(OrderExportJobStore.Job job) {
        return "COMPLETED".equals(job.status()) && job.artifact() != null;
    }

    private OrderExportArtifacts requireStorage() {
        var storage = artifacts.getIfUnique();
        if (storage == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        return storage;
    }
}
