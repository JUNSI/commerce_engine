package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;

/**
 * Admission authority for checkout orders.
 * Validates that the caller is authorized to place an order for the given input.
 */
public interface CheckoutAdmissionAuthority {
    void authorize(CommerceIdentityVerifier.Caller caller, CheckoutOrderInput input);
}
