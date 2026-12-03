package com.deepcommerce.apps.commerce.oms;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Provides an Integration bearer for one approved Commerce scope and operation. */
@FunctionalInterface
public interface CommerceOmsCredentials {
    enum Operation { HANDOFF, QUERY }

    Optional<String> authorization(TransactionScope scope, String connector, Operation operation);
}
