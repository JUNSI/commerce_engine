package com.deepcommerce.common.persistence.flyway;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Locale;

/** Read-only classifier for the deliberately bounded Store adoption path. */
public final class CanonicalHistoryGuard {
    private static final String LEGACY_HISTORY = "flyway_schema_history";
    private static final Set<String> CANONICAL_TABLES = Set.of("stores", "outbox_events", "consumed_events",
            "dead_letter_events", "idempotency_records", CanonicalMigrationManifest.OWNERSHIP_TABLE,
            CanonicalMigrationManifest.HISTORY_TABLE);
    private final String owner;

    public CanonicalHistoryGuard(String owner) {
        CanonicalMigrationManifest.requireOwner(owner);
        this.owner = owner;
    }

    /** @return true only when a checked legacy schema needs a new canonical version-zero marker. */
    public boolean verify(Connection connection) throws SQLException {
        if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())
                || connection.getCatalog() == null || connection.getCatalog().isBlank()) {
            reject("a selected MySQL database is required");
        }
        Set<String> tables = new HashSet<>();
        try (var statement = connection.prepareStatement(
                "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()")) {
            try (var rows = statement.executeQuery()) {
                while (rows.next()) tables.add(rows.getString(1));
            }
        }
        if (tables.contains(LEGACY_HISTORY)) verifyLegacyHistory(connection);
        boolean canonical = tables.contains(CanonicalMigrationManifest.HISTORY_TABLE);
        if (canonical && canonicalHistoryHasRows(connection, tables.contains(LEGACY_HISTORY))) {
            var allowed = new HashSet<>(CANONICAL_TABLES);
            if (tables.contains(LEGACY_HISTORY)) allowed.add(LEGACY_HISTORY);
            if (!tables.equals(allowed)) reject("unexpected canonical schema tables: " + tables);
            verifyOwner(connection);
            // Flyway's mandatory validation next checks the canonical migration checksum.
            return false;
        }
        // An empty canonical history is safe only before any canonical DDL has occurred.
        var initial = new HashSet<>(tables);
        initial.remove(CanonicalMigrationManifest.HISTORY_TABLE);
        if (initial.isEmpty()) return false;
        if (!initial.equals(Set.of(LEGACY_HISTORY, "stores"))) {
            reject("unrecognized nonempty schema; export history and schema for explicit adoption: " + tables);
        }
        verifyStoreV1Shape(connection);
        return !canonical;
    }

    private void verifyLegacyHistory(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version, type, script, checksum, success"
                     + " FROM flyway_schema_history ORDER BY installed_rank")) {
            if (!rows.next() || !"1".equals(rows.getString("version"))
                    || !"SQL".equals(rows.getString("type"))
                    || !"V1__init.sql".equals(rows.getString("script"))
                    || rows.getObject("checksum") == null
                    || rows.getInt("checksum") != CanonicalMigrationManifest.STORE_V1_CHECKSUM
                    || !rows.getBoolean("success") || rows.next()) {
                reject("unknown or failed legacy history; no baseline/repair will run");
            }
        }
    }

    private boolean canonicalHistoryHasRows(Connection connection, boolean legacyHistoryPresent) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version, type, script, success FROM ce_schema_history"
                     + " ORDER BY installed_rank")) {
            if (!rows.next()) return false;
            if ("BASELINE".equals(rows.getString("type"))) {
                if (!legacyHistoryPresent || !"0".equals(rows.getString("version"))
                        || !CanonicalMigrationManifest.ADOPTION_DESCRIPTION.equals(rows.getString("script"))
                        || !rows.getBoolean("success")) reject("unrecognized canonical adoption marker");
                // A baseline-only retry must still match the exact pre-adoption schema.
                if (!rows.next()) return false;
            }
            if (!"1".equals(rows.getString("version")) || !"SQL".equals(rows.getString("type"))
                    || !"V1__store_schema.sql".equals(rows.getString("script"))
                    || !rows.getBoolean("success") || rows.next()) {
                reject("unknown or failed canonical history; manual investigation required");
            }
            return true;
        }
    }

    private void verifyOwner(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT singleton_id, owner FROM ce_schema_owner")) {
            if (!rows.next() || rows.getInt(1) != 1 || !owner.equals(rows.getString(2)) || rows.next()) {
                reject("canonical database owner does not match " + owner);
            }
        }
    }

    private void verifyStoreV1Shape(Connection connection) throws SQLException {
        Map<String, String> expected = Map.of("id", "bigint|NO|auto_increment|null", "status", "varchar(24)|NO||ACTIVE",
                "created_at", "datetime(3)|NO|default_generated|CURRENT_TIMESTAMP(3)",
                "updated_at", "datetime(3)|NO|default_generated on update current_timestamp(3)|CURRENT_TIMESTAMP(3)");
        Map<String, String> actual = new HashMap<>();
        try (var statement = connection.prepareStatement("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, EXTRA, COLUMN_DEFAULT"
                + " FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stores'")) {
            try (var rows = statement.executeQuery()) {
                while (rows.next()) actual.put(rows.getString(1), rows.getString(2) + "|" + rows.getString(3)
                        + "|" + rows.getString(4).toLowerCase(Locale.ROOT) + "|" + normalizeDefault(rows.getString(5)));
            }
        }
        if (!actual.equals(expected)) reject("legacy Store V1 schema does not match the supported fingerprint");
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT INDEX_NAME, COLUMN_NAME, NON_UNIQUE FROM information_schema.STATISTICS"
                     + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stores'")) {
            if (!rows.next() || !"PRIMARY".equals(rows.getString(1)) || !"id".equals(rows.getString(2))
                    || rows.getInt(3) != 0 || rows.next()) reject("unknown legacy Store indexes");
        }
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ENGINE FROM information_schema.TABLES"
                     + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stores'")) {
            if (!rows.next() || !"InnoDB".equals(rows.getString(1))) reject("legacy Store requires InnoDB");
        }
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM information_schema.TRIGGERS"
                     + " WHERE TRIGGER_SCHEMA = DATABASE()")) {
            rows.next();
            if (rows.getInt(1) != 0) reject("legacy schema has unrecognized triggers");
        }
    }

    private static String normalizeDefault(String value) {
        return value != null && value.equalsIgnoreCase("current_timestamp(3)") ? "CURRENT_TIMESTAMP(3)" : String.valueOf(value);
    }

    private static void reject(String reason) {
        throw new IllegalStateException("Canonical migration refused: " + reason);
    }
}
