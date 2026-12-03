package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Production source and entrypoint; no definition, approval, transport or external provider executes. */
@Testcontainers
class ManagementIntegrationMigrationTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("management_integration_composer_fixture");
    private final ApplicationMigrationManifest manifest = new ApplicationMigrationManifest();
    private final ApplicationMigrationComposer composer = new ApplicationMigrationComposer();
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDisposableCatalog() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("config_entry_ownership", "role_permissions", "approval_steps", "reconciliation_discrepancies")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : tables()) jdbc.execute("DROP TABLE `" + table + "`");
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void emptyAndRepeatedMigrationUseOnlyTheApprovedOwnerSchema(String application) {
        composer.migrate(application, dataSource);
        assertEquals(manifest.tablesAtVersion(application, latestVersion(application)), Set.copyOf(tables()));
        assertEquals(application, jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals("application", jdbc.queryForObject("SELECT scope FROM ce_schema_owner", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_owner", Integer.class));
        assertEquals(latestVersion(application), jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        for (String table : tables()) {
            if (!Set.of("ce_schema_owner", "ce_schema_history").contains(table)) {
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class), table);
            }
        }
        assertTrue(List.of("orders", "payments", "stock", "reservations", "field_mappings", "approval_history")
                .stream().noneMatch(tables()::contains));
        var before = snapshot();
        composer.migrate(application, dataSource);
        assertEquals(before, snapshot());
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void platformPrefixRowsSurviveTheApplicationDomainSteps(String application) {
        prefix(application, 1);
        jdbc.update("INSERT INTO outbox_events(id,aggregate_type,aggregate_id,event_type,payload)"
                + " VALUES(11,'Fixture','external-fixture','fixture.event','{\"fixture\":true}')");
        jdbc.update("INSERT INTO consumed_events(id,event_id,event_type,handler_name)"
                + " VALUES(12,'fixture-event','fixture.event','fixture-handler')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        composer.migrate(application, dataSource);
        assertPreviousTables(before);
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE version='1' ORDER BY installed_rank"));
        assertEquals(manifest.tablesAtVersion(application, latestVersion(application)), Set.copyOf(tables()));
    }

    private static int latestVersion(String application) {
        return application.equals("management") ? 6 : 5;
    }

    @Test
    void existingConfigScopeTextDoesNotCreateATenantGrantOnUpgrade() {
        prefix("management", 4);
        jdbc.update("INSERT INTO config_entries(id,config_key,config_value,scope) "
                + "VALUES (51,'fixture.policy','historical-draft','tenant-a'),(52,NULL,'unresolved','GROUP')");
        var drafts = jdbc.queryForList("SELECT * FROM config_entries ORDER BY id");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");

        composer.migrate("management", dataSource);
        assertEquals(drafts, jdbc.queryForList("SELECT * FROM config_entries ORDER BY id"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=4 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM config_entry_ownership", Integer.class));
        var wrongKey = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO config_entry_ownership VALUES(51,'tenant-a','maison-a','wrong.policy',0)"));
        assertTrue(wrongKey.getMessage().contains("fk_config_entry_ownership_key"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void domainPrefixFactsAndHistorySurviveTheThirdMigration(String application) {
        prefix(application, 2);
        if (application.equals("management")) {
            jdbc.update("INSERT INTO approval_instances(id,instance_no,chain_code,target_type,target_id,initiator,status,"
                    + "current_step,total_steps,started_at,sod_checked) VALUES(21,'FIXTURE-APPROVAL','FIXTURE-CHAIN',"
                    + "'CONFIG','fixture-draft','fixture-author','PENDING',1,2,'2026-01-02 03:04:05.123456',0)");
            jdbc.update("INSERT INTO approval_steps(id,instance_id,step_order,role,status) VALUES(22,21,1,'fixture-reviewer','PENDING')");
            jdbc.update("INSERT INTO config_history(id,config_key,config_value,changed_by,change_type,approval_instance_no)"
                    + " VALUES(23,'fixture.policy','opaque-draft-fixture','fixture-author','DRAFT','FIXTURE-APPROVAL')");
        } else {
            jdbc.update("INSERT INTO message_audits(id,vendor,direction,biz_key,payload,status,created_at)"
                    + " VALUES(21,'non-PSP-fixture','IN','EXTERNAL-REF','{\"fixture\":true}','PENDING_VERIFY','2026-01-02 03:04:05.123456')");
        }
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        composer.migrate(application, dataSource);
        assertPreviousTables(before);
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE version IN ('1','2') ORDER BY installed_rank"));
        var added = new java.util.HashSet<>(manifest.tablesAtVersion(application, latestVersion(application)));
        added.removeAll(manifest.tablesAtVersion(application, 2));
        for (String table : added) assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void wrongOwnerCannotApplyPendingMigration(String application) {
        prefix(application, 2);
        jdbc.update("UPDATE ce_schema_owner SET owner='commerce'");
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate(application, dataSource));
        assertTrue(failure.getMessage().contains("owner/scope mismatch"));
        assertEquals(before, snapshot());
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void aDifferentApplicationCannotAdoptTheCatalog(String application) {
        prefix(application, 2);
        var before = snapshot();
        String other = application.equals("management") ? "integration" : "management";
        assertThrows(IllegalStateException.class, () -> composer.migrate(other, dataSource));
        assertEquals(before, snapshot());
    }

    @ParameterizedTest
    @ValueSource(strings = {"management", "integration"})
    void nonemptyLegacyCatalogRequiresExplicitAdoptionBeforeHistoryCreation(String application) {
        jdbc.execute("CREATE TABLE legacy_input(id BIGINT PRIMARY KEY,amount DECIMAL(18,2))");
        jdbc.update("INSERT INTO legacy_input VALUES(31,1234.56)");
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate(application, dataSource));
        assertTrue(failure.getMessage().contains("explicit cross-database adoption mapping"));
        assertEquals(before, snapshot());
        assertFalse(tables().contains("ce_schema_history"));
    }

    @ParameterizedTest
    @MethodSource("unsafeCatalogCases")
    void unknownHistoryOrCatalogCannotApplyPendingDdl(String application, String corruption) {
        prefix(application, 2);
        switch (corruption) {
            case "future" -> jdbc.update("UPDATE ce_schema_history SET version='99' WHERE version='2'");
            case "failed" -> jdbc.update("UPDATE ce_schema_history SET success=0 WHERE version='2'");
            case "empty" -> jdbc.update("DELETE FROM ce_schema_history");
            case "baseline" -> jdbc.update("UPDATE ce_schema_history SET type='BASELINE' WHERE version='2'");
            case "checksum" -> jdbc.update("UPDATE ce_schema_history SET checksum=1234 WHERE version='2'");
            case "extra-table" -> {
                jdbc.execute("CREATE TABLE unexpected_input(id BIGINT PRIMARY KEY)");
                jdbc.update("INSERT INTO unexpected_input VALUES(41)");
            }
            default -> throw new AssertionError("Unknown corruption fixture");
        }
        var before = snapshot();
        assertThrows(RuntimeException.class, () -> composer.migrate(application, dataSource));
        assertEquals(before, snapshot());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history WHERE version='3'", Integer.class));
    }

    private static Stream<Arguments> unsafeCatalogCases() {
        return Stream.of("management", "integration").flatMap(application ->
                Stream.of("future", "failed", "empty", "baseline", "checksum", "extra-table")
                        .map(corruption -> Arguments.of(application, corruption)));
    }

    private void prefix(String application, int version) {
        Flyway.configure().locations("classpath:" + manifest.resourceDirectory(application))
                .table("ce_schema_history").target(Integer.toString(version))
                .placeholders(composer.placeholders(application)).dataSource(dataSource).load().migrate();
    }

    private void assertPreviousTables(Map<String, List<Map<String, Object>>> before) {
        for (var table : before.entrySet()) {
            String projection = table.getValue().isEmpty() ? "*" : String.join(",", table.getValue().get(0).keySet());
            assertEquals(table.getValue(), jdbc.queryForList("SELECT " + projection + " FROM `" + table.getKey() + "`"), table.getKey());
        }
    }

    private List<String> tables() { return jdbc.queryForList("SHOW TABLES", String.class).stream().sorted().toList(); }
    private Map<String, List<Map<String, Object>>> snapshot() {
        var result = new java.util.TreeMap<String, List<Map<String, Object>>>();
        for (String table : tables()) result.put(table, jdbc.queryForList("SELECT * FROM `" + table + "`"));
        return result;
    }
}
