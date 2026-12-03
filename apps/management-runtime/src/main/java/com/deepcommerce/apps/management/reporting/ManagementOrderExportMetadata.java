package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;

/** Authorizes each Management request before delegating to the Commerce owner. */
@Service
public class ManagementOrderExportMetadata {
    private static final String REPORT_VIEW = "dc:report:view";

    public record Job(long id, String state, Integer rowCount) {}
    public record Jobs(List<Job> data, int page, int size, long totalElements, long totalPages) {}

    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<OrderExportReadAssignments> assignments;
    private final CommerceOrderExportMetadataClient commerce;

    ManagementOrderExportMetadata(VerifiedAdminIdentityClient identities,
            ObjectProvider<OrderExportReadAssignments> assignments, CommerceOrderExportMetadataClient commerce) {
        this.identities = identities;
        this.assignments = assignments;
        this.commerce = commerce;
    }

    public Jobs list(String authorization, TransactionScope scope, int page, int size) {
        authorize(authorization, scope);
        if (page < 0 || size < 1 || size > 200) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return commerce.list(scope, page, size);
    }

    public Job detail(String authorization, TransactionScope scope, long id) {
        authorize(authorization, scope);
        if (id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return commerce.detail(scope, id);
    }

    private void authorize(String authorization, TransactionScope scope) {
        var operator = identities.authenticate(authorization);
        if (scope == null || !operator.hasPermission(REPORT_VIEW)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var source = assignments.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        var snapshot = source.activeSnapshot().orElseThrow(ManagementOrderExportMetadata::unavailable);
        if (!snapshot.allows(operator.getUserId(), scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }

    static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
