package com.deepcommerce.payment;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Rejects an existing Payment schema whose migration history cannot be proven. */
@Component
public final class PaymentMigrationGuard implements FlywayMigrationStrategy {
    private static final String EXPECTED_V3 = "V3__platform_enhancements.sql";
    private static final String[] OWNED_TABLES = {
        "payments", "payment_transactions", "refunds", "reconciliation_records", "payment_rules",
        "outbox_events", "consumed_events"
    };

    @Override
    public void migrate(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        boolean historyExists = tableExists(jdbc, "flyway_schema_history");

        if (!historyExists) {
            for (String table : OWNED_TABLES) {
                if (tableExists(jdbc, table)) {
                    throw new IllegalStateException(
                            "Existing Payment tables without Flyway history require manual review");
                }
            }
        }
        if (historyExists) {
            var appliedV3 = jdbc.queryForList(
                    "SELECT script FROM flyway_schema_history WHERE version = '3' AND success = TRUE", String.class);
            if (appliedV3.size() > 1 || (!appliedV3.isEmpty() && !EXPECTED_V3.equals(appliedV3.get(0)))) {
                throw new IllegalStateException("Unknown Payment V3 migration history requires manual review");
            }
        }
        flyway.migrate();
    }

    private static boolean tableExists(JdbcTemplate jdbc, String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name = ?)",
                Boolean.class, name));
    }
}
