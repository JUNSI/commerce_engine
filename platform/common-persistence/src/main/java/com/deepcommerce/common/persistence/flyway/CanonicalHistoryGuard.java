package com.deepcommerce.common.persistence.flyway;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/** Read-only classifier for explicitly supported legacy fixture paths. */
public final class CanonicalHistoryGuard {
    private static final String LEGACY_HISTORY = "flyway_schema_history";
    private static final Set<String> PLATFORM_TABLES = Set.of("outbox_events", "consumed_events",
            "dead_letter_events", "idempotency_records", CanonicalMigrationManifest.OWNERSHIP_TABLE,
            CanonicalMigrationManifest.HISTORY_TABLE);
    private final String owner;
    private final CanonicalMigrationManifest.Definition definition;

    public CanonicalHistoryGuard(String owner) {
        CanonicalMigrationManifest.requireOwner(owner);
        this.owner = owner;
        this.definition = CanonicalMigrationManifest.definition(owner);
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
        int canonicalVersion = canonical ? canonicalVersion(connection, tables.contains(LEGACY_HISTORY)) : 0;
        if (canonicalVersion > 0) {
            var allowed = new HashSet<>(PLATFORM_TABLES);
            allowed.addAll(definition.domainTables());
            if (canonicalVersion >= 3) allowed.add("inbox_aggregate_versions");
            if (tables.contains(LEGACY_HISTORY)) allowed.add(LEGACY_HISTORY);
            if (!tables.equals(allowed)) reject("unexpected canonical schema tables: " + tables);
            verifyOwner(connection);
            // Flyway's mandatory validation next checks the canonical migration checksum.
            return false;
        }
        // A verified version-zero-only history can resume only from the original legacy shape.
        var initial = new HashSet<>(tables);
        initial.remove(CanonicalMigrationManifest.HISTORY_TABLE);
        if (initial.isEmpty()) return false;
        var expectedInitial = new HashSet<>(definition.legacyTables());
        expectedInitial.add(LEGACY_HISTORY);
        if (!initial.equals(expectedInitial)) {
            reject("unrecognized nonempty schema; export history and schema for explicit adoption: " + tables);
        }
        verifyNoUnrecognizedConstraints(connection);
        LegacySchemaFingerprint.verify(connection, owner, definition.legacyTables());
        verifyNoTriggers(connection);
        if (CanonicalMigrationManifest.ORDER_OWNER.equals(owner)) verifyOrderV1Data(connection);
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
                    || rows.getInt("checksum") != definition.legacyChecksum()
                    || !rows.getBoolean("success") || rows.next()) {
                reject("unknown or failed legacy history; no baseline/repair will run");
            }
        }
    }

    private int canonicalVersion(Connection connection, boolean legacyHistoryPresent) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version, type, script, success FROM ce_schema_history"
                     + " ORDER BY installed_rank")) {
            if (!rows.next()) reject("empty canonical history has no adoption marker; explicit recovery is required");
            if ("BASELINE".equals(rows.getString("type"))) {
                if (!legacyHistoryPresent || !"0".equals(rows.getString("version"))
                        || !definition.adoptionDescription().equals(rows.getString("script"))
                        || !rows.getBoolean("success")) reject("unrecognized canonical adoption marker");
                // A baseline-only retry must still match the exact pre-adoption schema.
                if (!rows.next()) return 0;
            }
            if (!"1".equals(rows.getString("version")) || !"SQL".equals(rows.getString("type"))
                    || !definition.canonicalScript().equals(rows.getString("script"))
                    || !rows.getBoolean("success")) {
                reject("unknown or failed canonical history; manual investigation required");
            }
            int version = 1;
            var scripts = java.util.List.of(definition.canonicalScript(),
                    CanonicalMigrationManifest.OUTBOX_MIGRATION_SCRIPT, CanonicalMigrationManifest.INBOX_MIGRATION_SCRIPT);
            while (rows.next()) {
                version++;
                if (version > scripts.size() || !Integer.toString(version).equals(rows.getString("version"))
                        || !"SQL".equals(rows.getString("type")) || !scripts.get(version - 1).equals(rows.getString("script"))
                        || !rows.getBoolean("success")) {
                    reject("unknown or failed canonical history; manual investigation required");
                }
            }
            return version;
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

    private void verifyNoTriggers(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM information_schema.TRIGGERS"
                     + " WHERE TRIGGER_SCHEMA = DATABASE()")) {
            rows.next();
            if (rows.getInt(1) != 0) reject("legacy schema has unrecognized triggers");
        }
    }

    private void verifyNoUnrecognizedConstraints(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS"
                     + " WHERE CONSTRAINT_SCHEMA=DATABASE() AND CONSTRAINT_TYPE NOT IN ('PRIMARY KEY','UNIQUE')")) {
            rows.next();
            if (rows.getInt(1) != 0) reject("legacy schema has unrecognized foreign/check constraints");
        }
    }

    private void verifyOrderV1Data(Connection connection) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM order_idempotency")) {
            rows.next();
            if (rows.getLong(1) != 0) reject("Order V1 idempotency records require an approved replay/backfill policy");
        }
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM order_items i LEFT JOIN orders o ON o.id=i.order_id"
                     + " WHERE o.id IS NULL OR i.currency IS NULL OR NOT REGEXP_LIKE(i.currency,'^[A-Z]{3}$','c')")) {
            rows.next();
            if (rows.getLong(1) != 0) reject("Order V1 has orphan items or unknown item currency; no business facts will be invented");
        }
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM orders WHERE NOT REGEXP_LIKE(currency,'^[A-Z]{3}$','c')")) {
            rows.next();
            if (rows.getLong(1) != 0) reject("Order V1 has unknown currency representation");
        }
    }

    private static void reject(String reason) {
        throw new IllegalStateException("Canonical migration refused: " + reason);
    }
}
