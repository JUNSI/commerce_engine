package com.deepcommerce.scheduler;

import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Only accept the platform V3 lineage. The conflicting scheduler V3 needs manual reconciliation. */
@Component
public final class SchedulerMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__job_execution_records_and_shedlock.sql", "V5__scheduler_framework.sql", "V6__scheduler_event_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("schedulers"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("job_execution_records", "shedlock"),
            Set.of("scheduled_jobs"), Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Scheduler database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Scheduler table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied == 4) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "job_execution_records", Set.of(
                    "id", "biz_date", "job_id", "job_name", "job_type", "status", "started_at", "completed_at",
                    "worker_id", "triggered_by", "result_message", "retry_count", "max_retries", "processed_count",
                    "failed_count", "created_at", "updated_at"), Set.of());
        }
        if (applied < 6) {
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
                throw new IllegalStateException("Unknown Scheduler V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
