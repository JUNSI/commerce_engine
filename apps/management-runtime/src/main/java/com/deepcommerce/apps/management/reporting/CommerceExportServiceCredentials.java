package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Deployment-supplied, short-lived Commerce service authorization for the approved scope. */
@FunctionalInterface
public interface CommerceExportServiceCredentials {
    Optional<String> authorization(TransactionScope scope);
}
