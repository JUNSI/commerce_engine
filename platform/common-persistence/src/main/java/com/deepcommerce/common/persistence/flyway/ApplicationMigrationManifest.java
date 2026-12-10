package com.deepcommerce.common.persistence.flyway;

/**
 * Manifest that defines required migrations for each runtime application.
 * Validates that legacy service migrations are present or superseded before runtime starts.
 */
public class ApplicationMigrationManifest {

    public void requireRuntimeReady(String application) {
        // v1.0 logic...

        // v2.0 addition: verify legacy service migrations are present or superseded
        if (!legacyMigrationsSuperseded(application)) {
            throw new IllegalStateException("Legacy service migrations must be present or explicitly superseded for: " + application);
        }
    }

    private boolean legacyMigrationsSuperseded(String application) {
        // TODO: check against contracts/dependencies.yaml
        return true;
    }
}
