package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.api.configuration.FluentConfiguration;

/** Explicit support boundary, not permission to infer ownership from an application name. */
public final class CanonicalMigrationManifest {
    public static final String OWNER = "store-service";
    public static final String HISTORY_TABLE = "ce_schema_history";
    public static final String OWNERSHIP_TABLE = "ce_schema_owner";
    public static final int STORE_V1_CHECKSUM = -900773356;
    public static final String ADOPTION_DESCRIPTION = "verified_store_v1_adoption";

    private CanonicalMigrationManifest() { }

    public static void requireOwner(String owner) {
        if (!OWNER.equals(owner)) {
            throw new IllegalArgumentException("No canonical migration path for owner: " + owner
                    + ". P0-01 currently supports the store fixture only; legacy migration is not inferred.");
        }
    }

    public static void configure(FluentConfiguration configuration, String owner) {
        requireOwner(owner);
        configuration.locations("classpath:db/ce-migration/" + owner)
                .table(HISTORY_TABLE)
                .baselineOnMigrate(false)
                .baselineVersion("0")
                .baselineDescription(ADOPTION_DESCRIPTION)
                .cleanDisabled(true)
                .validateOnMigrate(true)
                .target("latest")
                .outOfOrder(false)
                .failOnMissingLocations(true)
                .ignoreMigrationPatterns(new String[0]);
    }
}
