package com.deepcommerce.adapterframework;

import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reject unknown histories before upgrading the standalone Adapter tables. */
public final class AdapterMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__message_audit.sql", "V2__outbox.sql", "V3__adapter_platform.sql",
            "V4__adapter_events.sql", "V5__adapter_mapping_and_reconciliation.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("message_audits"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("inbox_aggregate_versions"),
            Set.of("field_mappings", "reconciliation_tasks", "reconciliation_discrepancies"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var config = flyway.getConfiguration();
        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        if (database == null || "commerce_engine".equalsIgnoreCase(database)
                || config.getDefaultSchema() != null || config.getSchemas().length != 0) {
            throw new IllegalStateException("Standalone adapters require a dedicated database");
        }
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Adapter database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Adapter table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied < 5) {
            if (applied > 0) {
                StandaloneUpgradePreflight.requireLegacyTable(jdbc, "message_audits", Set.of("id", "vendor",
                        "direction", "biz_key", "operation", "payload", "response_payload", "status",
                        "error_message", "created_at"), Set.of());
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM information_schema.referential_constraints
                    WHERE constraint_schema=DATABASE() AND LOWER(constraint_name)='fk_transport_discrepancy_task')
                    """, Boolean.class))) {
                throw new IllegalStateException("Adapter reconciliation foreign key collision");
            }
        }
        if (applied < 4) {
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
                throw new IllegalStateException("Unknown Adapter V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
