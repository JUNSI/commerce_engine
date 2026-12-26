package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/**
 * Composes Flyway migrations for runtime applications.
 *
 * <p>Each runtime application owns its database and a unique migration location
 * {@code classpath:db/ce-application/<owner>}. Runtime classpaths also contain legacy
 * service jars with their own {@code db/migration} scripts, so the runtime must never scan
 * the shared {@code db/migration} location (it would collide on version numbers). Shared
 * platform DDL needed by a runtime is copied into its owner directory under the owner's
 * version sequence.</p>
 */
public class ApplicationMigrationComposer {

    private static final Set<String> SUPPORTED_OWNERS = Set.of("commerce", "payment", "integration", "management");

    public Flyway prepare(String owner, DataSource dataSource) {
        if (owner == null || !SUPPORTED_OWNERS.contains(owner)) {
            throw new IllegalArgumentException("Unsupported runtime migration owner: " + owner);
        }
        discoverExistingTables(dataSource);
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/ce-application/" + owner)
                .baselineOnMigrate(true)
                .validateOnMigrate(true)
                .outOfOrder(false)
                .load();
    }

    Set<String> discoverExistingTables(DataSource dataSource) {
        Set<String> tables = new HashSet<>();
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()")) {
            while (rs.next()) {
                tables.add(rs.getString(1).toLowerCase());
            }
        } catch (SQLException e) {
            // Schema discovery is diagnostic only; Flyway itself fails fast on an unavailable database.
            return tables;
        }
        return tables;
    }
}
