package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;

/**
 * Authority that grants permission to replay order search projections.
 */
public interface OrderSearchReplayAuthority {
    void authorize(CommerceIdentityVerifier.Caller caller);
}
