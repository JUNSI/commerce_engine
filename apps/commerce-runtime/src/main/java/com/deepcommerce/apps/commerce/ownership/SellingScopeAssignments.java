package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;

/** Provides exact selling assignments from the active, approved configuration. */
@FunctionalInterface
public interface SellingScopeAssignments {
    boolean contains(TransactionScope scope);
}
