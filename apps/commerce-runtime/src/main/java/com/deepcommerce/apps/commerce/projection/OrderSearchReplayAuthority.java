package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.platform.ownership.TransactionScope;

/** Verify the bearer online and require a dedicated service replay grant on this exact selling tuple. */
@FunctionalInterface
public interface OrderSearchReplayAuthority {
    boolean allows(String authorization, TransactionScope scope);
}
