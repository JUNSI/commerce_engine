package com.deepcommerce.saga;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reject unknown histories before upgrading the standalone Saga tables. */
@Component
public final class SagaMigrationGuard implements FlywayMigrationStrategy {
    // Counts include the fractional V3.1 migration.
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__saga_step_enhancements.sql", "V3.1__saga_step_async.sql",
            "V4__saga_lock_expires.sql", "V5__saga_context.sql", "V6__saga_definitions.sql",
            "V7__platform_enhancements.sql", "V8__saga_events.sql", "V9__saga_instance_ownership.sql",
            "V10__saga_execution.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("saga_instances", "saga_steps"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of(), Set.of(), Set.of(), Set.of(), Set.of("saga_definitions"),
            Set.of("idempotency_records"), Set.of("inbox_aggregate_versions"), Set.of("saga_instance_ownership"),
            Set.of());
    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Saga database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                // The deployment V3 registry can predate standalone V6 (CREATE IF NOT EXISTS).
                if (applied == 6 && table.equals("saga_definitions") && tables.contains(table)) {
                    requireDeployedRegistry(jdbc);
                    continue;
                }
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Saga table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied >= 2 && applied < 9) {
            // The shared event enhancements land in V7 here, not V3.
            StandaloneUpgradePreflight.requireLegacyEvents(jdbc, applied >= 8 ? 3 : 2);
        }
        if (applied > 0 && applied < SCRIPTS.size()) {
            var instances = new HashSet<>(Set.of("id", "saga_type", "saga_key", "status", "current_step",
                    "payload", "locked_by", "locked_at", "created_at", "updated_at"));
            var steps = new HashSet<>(Set.of("id", "saga_instance_id", "step_name", "step_index", "status",
                    "input", "output", "error_message", "started_at", "completed_at"));
            if (applied >= 3) {
                steps.addAll(Set.of("step_timeout", "max_retry", "wait_condition", "on_result_mapping",
                        "timeout_action", "input_schema", "output_schema"));
            }
            if (applied >= 4) steps.add("async_step");
            if (applied >= 5) instances.add("lock_expires_at");
            if (applied >= 6) instances.add("context");
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "saga_instances", instances, Set.of());
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "saga_steps", steps, Set.of());
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM saga_instances) OR EXISTS(SELECT 1 FROM saga_steps)
                    """, Boolean.class))) {
                throw new IllegalStateException("Legacy Saga executions require dry-run and compensation reconciliation");
            }
        }
        flyway.migrate();
    }

    private static void requireDeployedRegistry(JdbcTemplate jdbc) {
        StandaloneUpgradePreflight.requireLegacyTable(jdbc, "saga_definitions",
                Set.of("id", "saga_type", "saga_name", "description", "yaml_content", "version", "active",
                        "created_at", "updated_at", "created_by", "updated_by"), Set.of());
        var columns = jdbc.queryForList("""
                SELECT CONCAT(column_name, ':', column_type, ':', is_nullable)
                FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='saga_definitions'
                """, String.class);
        var uniqueKeys = jdbc.queryForList("""
                SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index)
                FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='saga_definitions'
                    AND non_unique=0 GROUP BY index_name HAVING COUNT(*)=1 AND COUNT(sub_part)=0
                """, String.class);
        if (!Set.copyOf(columns).equals(Set.of("id:bigint:NO", "saga_type:varchar(64):NO",
                "saga_name:varchar(128):YES", "description:varchar(512):YES", "yaml_content:text:NO",
                "version:int:YES", "active:tinyint(1):YES", "created_at:datetime(3):YES",
                "updated_at:datetime(3):YES", "created_by:varchar(64):YES", "updated_by:varchar(64):YES"))
                || !uniqueKeys.containsAll(Set.of("id", "saga_type"))) {
            throw new IllegalStateException("Unknown deployed saga_definitions registry");
        }
    }

    private static int appliedVersions(JdbcTemplate jdbc) {
        var scripts = jdbc.query("""
                SELECT version, script, type, success, checksum
                FROM flyway_schema_history ORDER BY installed_rank
                """, (rs, index) -> {
            String version = index < SCRIPTS.size() ? SCRIPTS.get(index).split("__")[0].substring(1) : "unknown";
            String script = rs.getString("script");
            if (index >= SCRIPTS.size() || !version.equals(rs.getString("version"))
                    || !SCRIPTS.get(index).equals(script) || !"SQL".equals(rs.getString("type"))
                    || !rs.getBoolean("success") || rs.getObject("checksum") == null) {
                throw new IllegalStateException("Unknown Saga V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
