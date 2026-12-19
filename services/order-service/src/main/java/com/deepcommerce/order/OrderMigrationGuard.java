package com.deepcommerce.order;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/** V4 recreates the original key table. Never let it discard existing order receipts. */
@Component
public final class OrderMigrationGuard implements FlywayMigrationStrategy {
    @Override
    public void migrate(Flyway flyway) {
        var v4 = MigrationVersion.fromVersion("4");
        if (Arrays.stream(flyway.info().pending()).anyMatch(step -> v4.equals(step.getVersion()))) {
            var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
            int tables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables"
                    + " WHERE table_schema=DATABASE() AND table_name='order_idempotency'", Integer.class);
            if (tables != 0 && Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM order_idempotency)", Boolean.class))) {
                throw new IllegalStateException("Existing pre-V4 order receipts require explicit migration review");
            }
        }
        flyway.migrate();
    }
}
