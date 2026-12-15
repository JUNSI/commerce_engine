package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;

/** Operator authorization shared by the separate metadata and download permissions. */
@Component
@Import(VerifiedAdminIdentityClient.class)
@ConditionalOnProperty(prefix = "ce.management.operator-assignments.order-export", name = "enabled", havingValue = "true")
class ManagementOrderExportAccess {
    record ActiveOperator(String subject, TransactionScope scope) {}
    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<OrderExportReadAssignments> assignments;

    ManagementOrderExportAccess(VerifiedAdminIdentityClient identities, ObjectProvider<OrderExportReadAssignments> assignments) {
        this.identities = identities;
        this.assignments = assignments;
    }

    void authorize(String authorization, TransactionScope scope, String permission) {
        authorize(identities.authenticate(authorization), scope, permission);
    }

    TransactionScope requireActiveScope(String authorization, String permission) {
        return requireActiveOperator(authorization, permission).scope();
    }

    ActiveOperator requireActiveOperator(String authorization, String permission) {
        var operator = identities.authenticate(authorization);
        var scope = operator.getActiveTransactionScope();
        authorize(operator, scope, permission);
        return new ActiveOperator(operator.getUserId(), scope);
    }

    private void authorize(UserContext operator, TransactionScope scope, String permission) {
        if (scope == null || !scope.equals(operator.getActiveTransactionScope())
                || operator.getUserId() == null || operator.getUserId().isBlank()
                || !("dc:report:view".equals(permission) || "dc:report:export".equals(permission))
                || !operator.hasPermission(permission)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var source = assignments.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        var snapshot = source.activeSnapshot().orElseThrow(ManagementOrderExportAccess::unavailable);
        if (!snapshot.allows(operator.getUserId(), scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }

    static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
