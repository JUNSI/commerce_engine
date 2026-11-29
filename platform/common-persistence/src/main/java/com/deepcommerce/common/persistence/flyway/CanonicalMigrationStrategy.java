package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;

/** The guarded application entrypoint. Existing histories are never repaired or rewritten. */
public final class CanonicalMigrationStrategy implements FlywayMigrationStrategy {
    private final String owner;

    public CanonicalMigrationStrategy(String owner) {
        CanonicalMigrationManifest.requireOwner(owner);
        this.owner = owner;
    }

    @Override
    public void migrate(Flyway flyway) {
        // Check the effective configuration, including later customizers, before touching a DB.
        var config = flyway.getConfiguration();
        String expectedLocation = "classpath:db/ce-migration/" + owner;
        if (!CanonicalMigrationManifest.HISTORY_TABLE.equals(config.getTable())
                || config.isBaselineOnMigrate() || !config.isCleanDisabled()
                || !config.isValidateOnMigrate() || config.isOutOfOrder()
                || config.isSkipExecutingMigrations() || config.isCleanOnValidationError()
                || !MigrationVersion.LATEST.equals(config.getTarget())
                || !"0".equals(config.getBaselineVersion().toString())
                || !CanonicalMigrationManifest.definition(owner).adoptionDescription().equals(config.getBaselineDescription())
                || !config.isFailOnMissingLocations()
                || config.getIgnoreMigrationPatterns().length != 0
                || config.getLocations().length != 1
                || !expectedLocation.equals(config.getLocations()[0].getDescriptor())
                || config.getSchemas().length != 0
                || config.getDefaultSchema() != null
                || config.getInitSql() != null && !config.getInitSql().isBlank()) {
            throw new IllegalStateException("Unsafe canonical Flyway configuration for " + owner
                    + ": " + Arrays.toString(config.getLocations()));
        }
        boolean adopt;
        try (Connection connection = config.getDataSource().getConnection()) {
            adopt = new CanonicalHistoryGuard(owner).verify(connection);
        } catch (SQLException e) {
            throw new IllegalStateException("Canonical migration preflight failed; no migration attempted", e);
        }
        // Only a recognized legacy V1 schema can establish version zero in the NEW table.
        // No existing legacy history row changes. Unknown/nonempty schemas never reach this call.
        if (adopt) flyway.baseline();
        flyway.migrate();
    }
}
