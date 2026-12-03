package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;

/** Credentials delegated specifically for reading export artifacts. */
@FunctionalInterface
public interface CommerceExportDownloadCredentials {
    Optional<String> authorization(TransactionScope scope);
}
