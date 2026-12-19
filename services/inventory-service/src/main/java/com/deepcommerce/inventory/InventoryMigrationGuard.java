package com.deepcommerce.inventory;

import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Only upgrade a contiguous, successful standalone Inventory history. Flyway checks the checksums. */
@Component
public final class InventoryMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql", "V4__inventory_entity_schema.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("stock", "reservation_log"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("reservations", "back_in_stock_registrations", "inventory_ownership",
                    "inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        boolean hasHistory = tables.contains("flyway_schema_history");
        int applied = hasHistory ? appliedVersions(jdbc) : 0;
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Inventory table " + table
                            + (hasHistory ? " inconsistent with migration history" : " without Flyway history")
                            + " requires manual review");
                }
            }
        }
        if (applied > 0 && applied < 4
                && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM reservation_log)", Boolean.class))) {
            throw new IllegalStateException("Legacy reservation_log requires reconciliation before Inventory V4");
        }
        if (applied > 0 && applied < 4) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "stock", Set.of("id", "sku_id", "channel_id",
                    "quantity_available", "quantity_reserved", "version", "created_at", "updated_at"), Set.of());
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
                throw new IllegalStateException("Unknown Inventory V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
