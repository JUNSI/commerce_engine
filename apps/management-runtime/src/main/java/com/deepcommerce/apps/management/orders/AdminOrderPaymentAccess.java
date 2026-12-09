package com.deepcommerce.apps.management.orders;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

@FunctionalInterface
public interface AdminOrderPaymentAccess {
    Optional<Boolean> allows(String subject, TransactionScope scope);
}
