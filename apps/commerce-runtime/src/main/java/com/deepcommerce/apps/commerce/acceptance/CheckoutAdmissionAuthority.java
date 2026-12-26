package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Objects;
import java.util.UUID;

/** Select the exact checkout already admitted for this verified buyer, including on retries. */
public interface CheckoutAdmissionAuthority {
    Selection authorize(Caller caller, CheckoutOrderInput input);

    record Selection(TransactionScope scope, long cartId, UUID quoteId) {
        public Selection {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(quoteId);
            if (cartId <= 0) throw new IllegalArgumentException("Missing checkout");
        }
    }
}
