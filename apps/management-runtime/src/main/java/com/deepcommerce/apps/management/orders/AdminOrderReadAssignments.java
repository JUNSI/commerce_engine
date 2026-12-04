package com.deepcommerce.apps.management.orders;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Trusted assignment of a verified admin subject to the requested order scope. */
@FunctionalInterface
public interface AdminOrderReadAssignments {
    Optional<Boolean> allows(String subject, TransactionScope scope);
}
