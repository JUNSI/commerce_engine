package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;

/** Application entry points for authorized order CSV job admission and download. */
@Service
@Profile("commerce-api")
public class CommerceOrderExportJobs {
    public record Status(long id, String state, Integer rowCount) {}

    private final OrderExportJobStore jobs;
    private final ObjectProvider<OrderExportArtifacts> artifacts;

    CommerceOrderExportJobs(OrderExportJobStore jobs, ObjectProvider<OrderExportArtifacts> artifacts) {
        this.jobs = jobs;
        this.artifacts = artifacts;
    }

    public long submit(Caller caller, TransactionScope scope, OrderReportFilter filter) {
        CommerceOrderReporting.authorize(caller, scope, filter);
        requireStorage();
        return jobs.submit(scope, filter);
    }

    public Status status(Caller caller, TransactionScope scope, long id) {
        var job = authorizedJob(caller, scope, id);
        return new Status(job.id(), job.status(), job.rowCount());
    }

    public void download(Caller caller, TransactionScope scope, long id, OutputStream target) throws IOException {
        var job = authorizedJob(caller, scope, id);
        if (!"COMPLETED".equals(job.status()) || job.artifact() == null) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        try (var source = requireStorage().open(job.artifact())) {
            source.transferTo(target);
        }
    }

    private OrderExportJobStore.Job authorizedJob(Caller caller, TransactionScope scope, long id) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return jobs.find(scope, id).orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    private OrderExportArtifacts requireStorage() {
        var storage = artifacts.getIfUnique();
        if (storage == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        return storage;
    }
}
