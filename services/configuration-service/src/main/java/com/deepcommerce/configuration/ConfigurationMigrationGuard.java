package com.deepcommerce.configuration;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Do not silently shadow legacy configurations or adopt untracked approval tables. */
@Component
public final class ConfigurationMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__approval_engine.sql", "V5__configuration_entity_schema.sql", "V6__configuration_event_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("configurations"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("approval_chains", "approval_instances", "approval_steps", "config_history"),
            Set.of("config_entries", "feature_flags", "compliance_rules"), Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Configuration database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Configuration table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 5) {
            int extraColumns = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'configurations'
                      AND column_name NOT IN ('id', 'status', 'created_at', 'updated_at')
                    """, Integer.class);
            if (extraColumns != 0) {
                throw new IllegalStateException("Untracked Configuration columns require manual review");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM configurations)", Boolean.class))) {
                throw new IllegalStateException("Legacy configurations require reconciliation before Configuration V5");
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
                throw new IllegalStateException("Unknown Configuration V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
