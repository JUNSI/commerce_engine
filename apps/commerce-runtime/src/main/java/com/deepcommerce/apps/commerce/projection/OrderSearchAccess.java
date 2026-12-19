package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.ownership.TransactionScope;

/** Resolve only an order visible to this bearer. Bind the same authorized predicate again after remote I/O. */
public interface OrderSearchAccess {
    record Revision(long orderId, long version, String status, String channel) {}

    @FunctionalInterface
    interface Selection {
        Revision current();
    }

    Selection authorize(String bearer, Kind kind, TransactionScope scope, String number);
}
