package com.deepcommerce.store;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Do not infer store capabilities or ownership from a legacy status field. */
@Component
public final class StoreMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__store_channels.sql", "V5__store_entity_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("stores"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"), Set.of(),
            Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Store database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Store table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 5) {
            // The competing V2 could commit opening_hours before failing on the existing status column.
            int extraColumns = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'stores'
                      AND column_name NOT IN ('id', 'status', 'created_at', 'updated_at')
                      AND (? < 4 OR column_name NOT IN (
                          'channels', 'edd_type', 'edd_lead_time_hours', 'edd_cutoff_time'))
                    """, Integer.class, applied);
            if (extraColumns != 0) {
                throw new IllegalStateException("Untracked Store columns require manual review");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM stores)", Boolean.class))) {
                throw new IllegalStateException("Legacy stores require reconciliation before Store V5");
            }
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
                throw new IllegalStateException("Unknown Store V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
