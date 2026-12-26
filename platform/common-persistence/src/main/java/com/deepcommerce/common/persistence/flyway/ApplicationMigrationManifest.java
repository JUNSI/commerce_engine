package com.deepcommerce.common.persistence.flyway;

/**
 * Manifest that defines required migrations for each runtime application.
 * Runtime startup verifies that the owner is registered before Flyway runs.
 */
public class ApplicationMigrationManifest {

    private static final java.util.Set<String> REGISTERED_OWNERS = java.util.Set.of(
        "commerce", "payment", "integration", "management"
    );

    public void requireRuntimeReady(String application) {
        if (application == null || !REGISTERED_OWNERS.contains(application)) {
            throw new IllegalStateException("Runtime application is not registered for migrations: " + application);
        }
    }
}
