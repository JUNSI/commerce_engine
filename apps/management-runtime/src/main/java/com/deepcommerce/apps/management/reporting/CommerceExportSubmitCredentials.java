package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Issues a Commerce submit bearer bound to the verified operator and four-part scope. */
@FunctionalInterface
public interface CommerceExportSubmitCredentials {
    Optional<String> authorization(String operator, TransactionScope scope);
}
