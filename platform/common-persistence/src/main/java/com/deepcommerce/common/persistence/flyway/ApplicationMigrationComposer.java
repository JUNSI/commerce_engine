package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Map;

/** Application-owned chain entrypoint. No domain/legacy histories are consolidated automatically. */
public final class ApplicationMigrationComposer {
    private final ApplicationMigrationManifest manifest;

    public ApplicationMigrationComposer() { this(new ApplicationMigrationManifest()); }

    // Test injection is package-private; no runtime configuration can replace the approved full map.
    ApplicationMigrationComposer(ApplicationMigrationManifest manifest) { this.manifest = manifest; }

    public void migrate(String application, DataSource dataSource) {
        prepare(application, dataSource).migrate();
    }

    /** Build the validated migration for the application's normal startup lifecycle. */
    public Flyway prepare(String application, DataSource dataSource) {
        manifest.requireRuntimeReady(application); // Before even Flyway's eager connection/type detection.
        try (Connection connection = dataSource.getConnection()) {
            verifyCatalog(connection, application);
        } catch (SQLException e) {
            throw new IllegalStateException("Application migration preflight failed; no migration attempted", e);
        }
        return Flyway.configure().locations("classpath:" + manifest.resourceDirectory(application))
                .table("ce_schema_history").baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true)
                .outOfOrder(false).target("latest").failOnMissingLocations(true).ignoreMigrationPatterns(new String[0])
                .placeholders(placeholders(application)).dataSource(dataSource).load();
    }

    Map<String, String> placeholders(String application) {
        return Map.of("ce_application_owner", manifest.application(application).databaseOwner(), "ce_schema_scope", manifest.schemaScope());
    }

    private void verifyCatalog(Connection connection, String application) throws SQLException {
        if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())
                || connection.getCatalog() == null || connection.getCatalog().isBlank()) reject("selected MySQL catalog required");
        var tables = new HashSet<String>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT TABLE_NAME,TABLE_TYPE FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()")) {
            while (rows.next()) {
                if (!"BASE TABLE".equals(rows.getString(2))) reject("unrecognized view in application catalog");
                tables.add(rows.getString(1));
            }
        }
        if (tables.isEmpty()) return;
        if (tables.contains("flyway_schema_history") || !tables.contains("ce_schema_history")) {
            reject("nonempty/legacy catalog needs an explicit cross-database adoption mapping");
        }
        int version = 0;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version,type,script,success FROM ce_schema_history ORDER BY installed_rank")) {
            while (rows.next()) {
                if (version >= manifest.scripts(application).size() || !Integer.toString(version + 1).equals(rows.getString(1))
                        || !"SQL".equals(rows.getString(2)) || !manifest.scripts(application).get(version).equals(rows.getString(3))
                        || !rows.getBoolean(4)) reject("unknown, baseline, or failed application history");
                version++;
            }
        }
        if (version == 0) reject("empty application history requires explicit recovery");
        if (!tables.equals(manifest.tablesAtVersion(application, version))) reject("application tables do not match the verified migration prefix");
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT singleton_id,owner,scope FROM ce_schema_owner")) {
            if (!rows.next() || rows.getInt(1) != 1
                    || !manifest.application(application).databaseOwner().equals(rows.getString(2))
                    || !manifest.schemaScope().equals(rows.getString(3)) || rows.next()) reject("application owner/scope mismatch");
        }
        // The next Flyway migrate validates all applied checksums before pending DDL.
    }

    private static void reject(String reason) {
        throw new IllegalStateException("Application migration refused: " + reason);
    }
}
