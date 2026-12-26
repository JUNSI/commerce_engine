package com.deepcommerce.cdc;

import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Keep relay persistence separate from Debezium's order source. */
@Component
public final class RelayMigrationGuard implements FlywayMigrationStrategy {
    private static final Set<String> TABLES = Set.of("flyway_schema_history", "consumed_events",
            "dead_letter_events", "idempotency_records", "inbox_aggregate_versions", "outbox_events");
    private final String source;

    public RelayMigrationGuard(@Value("${cdc.mysql.database:order_db}") String source) {
        this.source = source;
    }

    @Override
    public void migrate(Flyway flyway) {
        var config = flyway.getConfiguration();
        var jdbc = new JdbcTemplate(config.getDataSource());
        String target = jdbc.queryForObject("SELECT DATABASE()", String.class);
        if (target == null || !source.matches("[A-Za-z0-9_]+") || source.equalsIgnoreCase(target)
                || config.getDefaultSchema() != null || config.getSchemas().length != 0) {
            throw new IllegalStateException("Relay requires a dedicated schema separate from the CDC source");
        }
        if (config.getLocations().length != 1
                || !"classpath:db/relay".equals(config.getLocations()[0].getDescriptor())) {
            throw new IllegalStateException("Unexpected relay migration location");
        }
        var tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()
                """, String.class);
        if (!tables.isEmpty()) {
            if (!Set.copyOf(tables).equals(TABLES)) {
                throw new IllegalStateException("Unexpected relay tables require manual review");
            }
            var scripts = jdbc.queryForList("""
                    SELECT CASE WHEN version='1' AND success=1 AND type='SQL' AND checksum IS NOT NULL
                        THEN script ELSE 'invalid' END FROM flyway_schema_history
                    """, String.class);
            if (!scripts.equals(List.of("V1__relay_events.sql"))) {
                throw new IllegalStateException("Unknown relay migration history");
            }
        }
        flyway.migrate();
    }
}
