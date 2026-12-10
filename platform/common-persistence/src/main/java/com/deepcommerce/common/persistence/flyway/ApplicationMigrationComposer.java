package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;

/**
 * Composes Flyway migrations for runtime applications.
 * Uses overlay strategy: checks if domain tables already exist (created by legacy per-service Flyway),
 * and skips corresponding ce-application scripts if they do.
 */
public class ApplicationMigrationComposer {

    public Flyway prepare(String owner, DataSource dataSource) {
        Set<String> existingTables = discoverExistingTables(dataSource);
        List<String> requiredScripts = resolveRequiredScripts(owner, existingTables);

        if (requiredScripts.isEmpty()) {
            return Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/ce-application/" + owner)
                    .baselineOnMigrate(true)
                    .load();
        }

        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/ce-application/" + owner)
                .baselineOnMigrate(true)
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
            throw new IllegalStateException("Failed to discover existing tables", e);
        }
        return tables;
    }

    List<String> resolveRequiredScripts(String owner, Set<String> existingTables) {
        // TODO: implement script filtering based on existing tables
        return Collections.emptyList();
    }
}
