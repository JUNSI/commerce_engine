package com.deepcommerce.cart;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reject unknown histories before upgrading the standalone Cart tables. */
@Component
public final class CartMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql",
            "V4__cart_checkout_fields.sql", "V5__cart_domain_tables.sql",
            "V6__cart_schema.sql", "V7__cart_events.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("carts"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of(), Set.of("cart_item_services", "cart_custom_line_items"),
            Set.of("cart_items", "cart_ownership"),
            Set.of("inbox_aggregate_versions"));

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        var tables = Set.copyOf(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class));
        int applied = tables.contains("flyway_schema_history") ? appliedVersions(jdbc) : 0;
        if (applied == 0 && !tables.isEmpty()) {
            throw new IllegalStateException("Untracked Cart database requires manual review");
        }
        for (int i = 0; i < INTRODUCED.size(); i++) {
            for (String table : INTRODUCED.get(i)) {
                if (tables.contains(table) != (i < applied)) {
                    throw new IllegalStateException("Cart table " + table + " inconsistent with migration history");
                }
            }
        }
        if (applied > 0 && applied < 6) {
            var columns = new HashSet<>(Set.of("id", "status", "created_at", "updated_at"));
            if (applied >= 4) {
                columns.addAll(Set.of("shipping_address", "billing_address", "invoice_type", "total_amount"));
            }
            if (applied >= 5) {
                columns.addAll(Set.of("consents", "comments", "shipping_address_snapshot",
                        "billing_address_snapshot", "edd_preference"));
            }
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "carts", columns,
                    Set.of("uk_carts_cart_no", "idx_cart_customer", "idx_cart_master", "idx_cart_status"));
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM carts)", Boolean.class))
                    || (applied >= 5 && Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS(SELECT 1 FROM cart_item_services) OR EXISTS(SELECT 1 FROM cart_custom_line_items)
                        """, Boolean.class)))) {
                throw new IllegalStateException("Legacy Cart rows require identity and ownership reconciliation");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM information_schema.referential_constraints
                    WHERE constraint_schema=DATABASE() AND LOWER(constraint_name)='fk_cart_items_cart')
                    """, Boolean.class))) {
                throw new IllegalStateException("Cart foreign key name collision");
            }
        }
        if (applied < 7) {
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
                throw new IllegalStateException("Unknown Cart V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
