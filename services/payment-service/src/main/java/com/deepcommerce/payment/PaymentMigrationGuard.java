package com.deepcommerce.payment;

import java.util.List;
import java.util.Set;

import com.deepcommerce.common.persistence.flyway.StandaloneUpgradePreflight;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Only upgrade a contiguous, successful standalone Payment history. Flyway checks the checksums. */
@Component
public final class PaymentMigrationGuard implements FlywayMigrationStrategy {
    private static final List<String> SCRIPTS = List.of(
            "V1__init.sql", "V2__outbox.sql", "V3__platform_enhancements.sql", "V4__payment_entity_schema.sql",
            "V5__payment_order_commands.sql");
    private static final List<Set<String>> INTRODUCED = List.of(
            Set.of("payments", "payment_transactions"),
            Set.of("outbox_events", "consumed_events", "dead_letter_events"),
            Set.of("idempotency_records"),
            Set.of("refunds", "reconciliation_records", "payment_rules", "inbox_aggregate_versions"),
            Set.of("payment_order_commands"));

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
                    throw new IllegalStateException("Payment table " + table
                            + (hasHistory ? " inconsistent with migration history" : " without Flyway history")
                            + " requires manual review");
                }
            }
        }
        if (applied < 4) {
            if (jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM information_schema.table_constraints
                    WHERE constraint_schema = DATABASE() AND constraint_type = 'CHECK'
                    AND LOWER(constraint_name) = 'chk_transaction_identity')
                    """, Boolean.class)) {
                throw new IllegalStateException("Existing chk_transaction_identity requires manual review");
            }
            if (applied > 0) {
                StandaloneUpgradePreflight.requireLegacyTable(jdbc, "payments", Set.of("id", "payment_no", "order_id",
                        "provider", "method", "capture_type", "status", "amount", "currency", "third_party_trade_no",
                        "idempotency_key", "integration_type", "payment_link", "expiry_date", "antifraud_decision",
                        "antifraud_provider", "manual_accept", "version", "created_at", "updated_at"),
                        Set.of("idx_payment_order_no"));
                StandaloneUpgradePreflight.requireLegacyTable(jdbc, "payment_transactions", Set.of("id", "payment_id",
                        "sub_no", "txn_type", "status", "amount", "provider_txn_id", "occurred_at"),
                        Set.of("uk_payment_transaction_no"));
                StandaloneUpgradePreflight.requireLegacyEvents(jdbc, applied);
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
                throw new IllegalStateException("Unknown Payment V" + version + " migration history requires manual review");
            }
            return script;
        });
        return scripts.size();
    }
}
