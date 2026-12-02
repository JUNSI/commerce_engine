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

@Testcontainers
class AtomicInboxMigrationTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("inbox_migrations");

    @ParameterizedTest
    @CsvSource({"commerce,25,26", "payment,5,6", "integration,4,5", "management,4,5", "order-service,2,3", "store-service,2,3"})
    void supportedPrefixesKeepUnverifiableHistoryAndInstallOnlyExplicitTenantScopedKeys(String owner, int previous, int latest) throws Exception {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        var jdbc = new JdbcTemplate(ds);
        try (var connection=ds.getConnection(); var statement=connection.createStatement()) {
            statement.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String table:jdbc.queryForList("SHOW TABLES",String.class)) statement.execute("DROP TABLE `"+table+"`");
            statement.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        boolean boundedLegacy=owner.endsWith("-service");
        var configuration=Flyway.configure().dataSource(ds);
        if (boundedLegacy) CanonicalMigrationManifest.configure(configuration,owner);
        else configuration.locations("classpath:db/ce-application/"+owner).table("ce_schema_history")
                .placeholders(new ApplicationMigrationComposer().placeholders(owner));
        Flyway.configure().configuration(configuration.load().getConfiguration()).target(Integer.toString(previous)).load().migrate();
        jdbc.update("INSERT INTO consumed_events(id,event_id,event_type,handler_name,created_at) "
                + "VALUES(17,'original-event-ID','original.type','original-consumer','2026-01-02 03:04:05.123')");
        var history=jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        var legacy=jdbc.queryForMap("SELECT * FROM consumed_events");
        migrate(owner,ds,configuration);
        assertEquals(latest,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history",Integer.class));
        assertEquals(history,jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=? ORDER BY installed_rank",previous));
        assertEquals(legacy,jdbc.queryForMap("SELECT "+String.join(",",legacy.keySet())+" FROM consumed_events"));
        var upgraded=jdbc.queryForMap("SELECT * FROM consumed_events");
        for (String column:List.of("tenant_id","aggregate_source","aggregate_id","aggregate_version","event_fingerprint","processing_token","outcome")) {
            assertNull(upgraded.get(column),"Never infer legacy "+column);
        }
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions",Integer.class));
        // Identical historical IDs are legitimate for explicitly known, distinct tenant/consumer scopes.
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name,tenant_id) VALUES('original-event-ID','fixture.type','consumer-A','tenant-A')");
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name,tenant_id) VALUES('original-event-ID','fixture.type','consumer-B','tenant-A')");
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name,tenant_id) VALUES('original-event-ID','fixture.type','consumer-A','tenant-a')");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name,tenant_id) VALUES('original-event-ID','fixture.type','consumer-A','tenant-A')"));
        var rows=jdbc.queryForList("SELECT * FROM consumed_events ORDER BY id");
        migrate(owner,ds,configuration);
        assertEquals(rows,jdbc.queryForList("SELECT * FROM consumed_events ORDER BY id"));
        if (boundedLegacy) {
            jdbc.update("UPDATE ce_schema_history SET script='unapproved-inbox.sql' WHERE version='3'");
            var rejected=jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
            assertThrows(IllegalStateException.class,()->migrate(owner,ds,configuration));
            assertEquals(rejected,jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank"));
            assertEquals(rows,jdbc.queryForList("SELECT * FROM consumed_events ORDER BY id"));
        }
    }

    private static void migrate(String owner,DriverManagerDataSource ds,org.flywaydb.core.api.configuration.FluentConfiguration configuration) {
        if (owner.endsWith("-service")) new CanonicalMigrationStrategy(owner).migrate(configuration.load());
        else new ApplicationMigrationComposer().migrate(owner,ds);
    }
}
