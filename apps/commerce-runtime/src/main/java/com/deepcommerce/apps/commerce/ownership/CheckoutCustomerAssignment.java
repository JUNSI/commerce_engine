package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Trusted mapping from a verified customer principal to the business buyer within a selling scope. */
@FunctionalInterface
public interface CheckoutCustomerAssignment {
    Optional<String> customerId(Caller principal, TransactionScope scope);
}
