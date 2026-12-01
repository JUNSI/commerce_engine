package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Additive four-owner upgrade: existing payload/history/facts survive and no legacy tenant is invented. */
@Testcontainers
class ReliableOutboxMigrationTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("outbox_migration_control");

    @ParameterizedTest
    @CsvSource({"commerce,23,24", "payment,4,5", "integration,3,4", "management,3,4"})
    void cleanUpgradeAndRestartPreserveOriginalFactsAndQuarantineUnknownContext(String owner, int previous, int latest) throws Exception {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        var jdbc = new JdbcTemplate(ds);
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String table : jdbc.queryForList("SHOW TABLES", String.class)) statement.execute("DROP TABLE `" + table + "`");
            statement.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        var composer = new ApplicationMigrationComposer();
        Flyway.configure().dataSource(ds).locations("classpath:db/ce-application/" + owner)
                .table("ce_schema_history").target(Integer.toString(previous))
                .placeholders(composer.placeholders(owner)).load().migrate();
        jdbc.update("INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload,destination,aggregate_version,trace_id) "
                + "VALUES('legacy-payment','original-aggregate','original.event.v1','{\"retained\":true}','original.route',19,'original-trace')");
        var legacy = jdbc.queryForList("SELECT * FROM outbox_events");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        composer.migrate(owner, ds);
        assertEquals(legacy, jdbc.queryForList("SELECT " + String.join(",", legacy.get(0).keySet()) + " FROM outbox_events"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=? ORDER BY installed_rank", previous));
        assertEquals(latest, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        var row = jdbc.queryForMap("SELECT * FROM outbox_events");
        for (String column : List.of("event_id", "tenant_id", "release_id", "source_service", "lease_token", "lease_until")) {
            assertNull(row.get(column), column + " must not be invented for historical rows");
        }
        composer.migrate(owner, ds);
        assertEquals(row, jdbc.queryForMap("SELECT * FROM outbox_events"));
        // Clean chain on the same disposable catalog, then restart verifies exact approved manifest registration.
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String table : jdbc.queryForList("SHOW TABLES", String.class)) statement.execute("DROP TABLE `" + table + "`");
            statement.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        composer.migrate(owner, ds);
        composer.migrate(owner, ds);
        assertEquals(latest, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class));
    }
}
