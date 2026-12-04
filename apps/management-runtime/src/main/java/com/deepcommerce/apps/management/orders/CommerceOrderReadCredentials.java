package com.deepcommerce.apps.management.orders;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Short-lived Commerce service authorization for the admin order-read capability. */
@FunctionalInterface
public interface CommerceOrderReadCredentials {
    Optional<String> authorization(TransactionScope scope);
}
