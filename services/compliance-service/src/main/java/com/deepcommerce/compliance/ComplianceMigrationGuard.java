package com.deepcommerce.compliance;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Never adopt untracked deployment tables or a failed V4 automatically. */
@Component
public final class ComplianceMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V3_1__compliance_tables.sql", "V4__compliance_rule_cols.sql", "V5__compliance_entity_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("compliances"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("compliance_checks", "compliance_rules", "compliance_blacklist"), Set.of(),
            Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Compliance database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Compliance table " + table + " inconsistent with migration history");
                }
            }
        }
        flyway.migrate();
    }

    private static int appliedVersions(JdbcTemplate jdbc) {
        var scripts = jdbc.query("""
                SELECT version, script, type, success, checksum
                FROM flyway_schema_history ORDER BY installed_rank
                """, (rs, index) -> {
            String version = rs.getString("version");
            String script = rs.getString("script");
            if (index >= SCRIPTS.size() || version == null
                    || !SCRIPTS.get(index).startsWith("V" + version.replace('.', '_') + "__")
                    || !SCRIPTS.get(index).equals(script) || !"SQL".equals(rs.getString("type"))
                    || !rs.getBoolean("success") || rs.getObject("checksum") == null) {
                throw new IllegalStateException("Unknown Compliance V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
