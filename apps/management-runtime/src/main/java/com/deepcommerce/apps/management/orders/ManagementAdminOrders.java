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
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
class ManagementAdminOrders {
    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<AdminOrderReadAssignments> assignments;
    private final CommerceAdminOrderReadClient commerce;
    private final ObjectProvider<ManagementOrderPayments> payments;

    ManagementAdminOrders(VerifiedAdminIdentityClient identities,
            ObjectProvider<AdminOrderReadAssignments> assignments, CommerceAdminOrderReadClient commerce,
            ObjectProvider<ManagementOrderPayments> payments) {
        this.identities = identities;
        this.assignments = assignments;
        this.commerce = commerce;
        this.payments = payments;
    }

    PageResult<Summary> list(String authorization, Filter filter) {
        return commerce.list(authorize(authorization).scope(), filter);
    }

    OrderDetail detail(String authorization, long id) {
        var access = authorize(authorization);
        var order = commerce.detail(access.scope(), id);
        var payment = access.paymentView() ? payments.getIfUnique() : null;
        return new OrderDetail(order, payment == null ? null : payment.read(access.subject(), access.scope().ownership(), order));
    }

    private Access authorize(String authorization) {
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
        return new Access(new Scope(scope, channels, stores), principal.getUserId(), principal.hasPermission("oc:payment:view"));
    }

    static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }

    record Scope(TransactionScope ownership, Set<String> channels, Set<String> stores) {}

    private record Access(Scope scope, String subject, boolean paymentView) {}

    record OrderDetail(@JsonUnwrapped Detail order,
                       @JsonInclude(JsonInclude.Include.NON_NULL) ManagementOrderPayments.Section payment) {}
}
