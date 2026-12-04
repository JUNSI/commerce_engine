package com.deepcommerce.apps.management.orders;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.common.web.dto.OrderReadViews;
import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.common.web.dto.OrderReadViews.Filter;
import com.deepcommerce.common.web.dto.OrderReadViews.Summary;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
class ManagementAdminOrders {
    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<AdminOrderReadAssignments> assignments;
    private final CommerceAdminOrderReadClient commerce;

    ManagementAdminOrders(VerifiedAdminIdentityClient identities,
            ObjectProvider<AdminOrderReadAssignments> assignments, CommerceAdminOrderReadClient commerce) {
        this.identities = identities;
        this.assignments = assignments;
        this.commerce = commerce;
    }

    PageResult<Summary> list(String authorization, Filter filter) {
        return commerce.list(authorize(authorization), filter);
    }

    Detail detail(String authorization, long id) {
        return commerce.detail(authorize(authorization), id);
    }

    private Scope authorize(String authorization) {
        var principal = identities.authenticate(authorization);
        var scope = principal.getActiveTransactionScope();
        var channels = principal.getChannelScope();
        var stores = principal.getStoreScope();
        if (scope == null || !principal.hasPermission("oc:order:view") || !OrderReadViews.hasBoundedChannels(channels)
                || !OrderReadViews.hasBoundedStores(stores)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var source = assignments.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        if (!source.allows(principal.getUserId(), scope).orElseThrow(ManagementAdminOrders::unavailable)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return new Scope(scope, channels, stores);
    }

    static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }

    record Scope(TransactionScope ownership, Set<String> channels, Set<String> stores) {}
}
