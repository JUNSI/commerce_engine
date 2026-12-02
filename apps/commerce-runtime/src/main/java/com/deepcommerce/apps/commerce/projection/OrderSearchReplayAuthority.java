package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.platform.ownership.TransactionScope;

/** Trusted deployment binding for the explicit order-search recovery grant. */
@FunctionalInterface
public interface OrderSearchReplayAuthority {
    boolean allows(Caller caller, TransactionScope scope);
}
