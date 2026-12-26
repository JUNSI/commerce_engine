package com.deepcommerce.customer;

import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reject unknown histories before upgrading the standalone Customer tables. */
@Component
public final class CustomerMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__customer_schema.sql", "V5__customer_events.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("customers"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("customer_addresses", "customer_consents", "customer_pii_records", "social_bindings"),
            Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Customer database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Customer table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 4) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "customers",
                    Set.of("id", "status", "created_at", "updated_at"),
                    Set.of("idx_cust_email", "idx_cust_mobile", "idx_cust_tier", "uk_customers_customer_no",
                            "uk_phone_hash", "idx_email_hash", "idx_name_pinyin"));
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM customers)", Boolean.class))) {
                throw new IllegalStateException("Legacy Customer rows require customer number reconciliation");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM information_schema.referential_constraints
                    WHERE constraint_schema=DATABASE() AND LOWER(constraint_name) IN
                    ('fk_customer_addresses_customer','fk_customer_consents_customer','fk_social_bindings_customer'))
                    """, Boolean.class))) {
                throw new IllegalStateException("Customer foreign key name collision");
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
                throw new IllegalStateException("Unknown Customer V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
