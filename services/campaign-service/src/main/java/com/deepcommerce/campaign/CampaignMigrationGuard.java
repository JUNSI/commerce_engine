package com.deepcommerce.campaign;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** V1-V5 contain no trusted campaign number, name, type or activity window. */
@Component
public final class CampaignMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__presale_support.sql", "V5__add_cms_fields.sql", "V6__campaign_entity_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("campaigns"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"), Set.of(), Set.of(),
            Set.of("campaign_ownership", "inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Campaign database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Campaign table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 6 && Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM campaigns)", Boolean.class))) {
            throw new IllegalStateException("Legacy campaigns require reconciliation before Campaign V6");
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
                throw new IllegalStateException("Unknown Campaign V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
