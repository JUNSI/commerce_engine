package com.deepcommerce.common.persistence.flyway;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

/** V1 records contain no job or document identity. Never manufacture those keys during an upgrade. */
public final class StandaloneDocumentUpgrade {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__document_fields.sql", "V5__document_events.sql");

    private StandaloneDocumentUpgrade() {}

    public static void migrate(Flyway flyway, String legacyTable) {
        String uniqueIndex = switch (legacyTable) {
            case "import-exports" -> "uk_job_no";
            case "retail-documents" -> "uk_document_no";
            default -> throw new IllegalArgumentException("Unknown document table");
        };
        List<Set<String>> introduced = List.of(
                Set.of(legacyTable),
                Set.of("outbox_events", "consumed_events", "dead_letter_events"),
                Set.of("idempotency_records"), Set.of(), Set.of("inbox_aggregate_versions"));
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked document database requires manual review");
        }
        for (int i = 0; i < introduced.size(); i++) {
            for (String table : introduced.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("document table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 4) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, legacyTable,
                    Set.of("id", "status", "created_at", "updated_at"), Set.of(uniqueIndex));
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM `" + legacyTable + "`)", Boolean.class))) {
                throw new IllegalStateException("Legacy " + legacyTable + " records require reconciliation before V4");
            }
        }
        if (applied < 5) {
            StandaloneUpgradePreflight.requireLegacyEvents(jdbc, applied);
        }
        flyway.migrate();
    }

    private static int appliedVersions(JdbcTemplate jdbc) {
        var scripts = jdbc.query("""
                SELECT version, script, type, success, checksum
                FROM flyway_schema_history ORDER BY installed_rank
                """, (rs, index) -> {
            String version = Integer.toString(index + 1);
            String script = rs.getString("script");
            if (index >= SCRIPTS.size() || !version.equals(rs.getString("version"))
                    || !SCRIPTS.get(index).equals(script) || !"SQL".equals(rs.getString("type"))
                    || !rs.getBoolean("success") || rs.getObject("checksum") == null) {
                throw new IllegalStateException("Unknown document V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
