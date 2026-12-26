package com.deepcommerce.importexport;

import com.deepcommerce.importexport.application.service.ImportJobService;
import com.deepcommerce.importexport.domain.entity.ImportJob;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
class ImportJobPersistenceTest extends AbstractIntegrationTest {
    @Autowired ImportJobService service;
    @Autowired ImportJobMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void freshSchemaIsRepeatable() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void jobLifecycleRetainsIdentifiersCountersAndTenant() {
        var row = new ImportJob();
        row.setJobName("sample");
        row.setJobType("IMPORT");
        row.setEntityType("PRODUCT");
        row.setTotalRecords(7);
        row.setTenantId("test-scope");
        var saved = service.create(row);
        assertThat(saved.getJobNo()).startsWith("JOB");
        var id = saved.getId();
        assertThat(service.findByJobNo(saved.getJobNo()).getStatus()).isEqualTo("PENDING");
        assertThat(service.start(id).getStartedAt()).isNotNull();
        service.complete(id, 5, 2, "two rejected");
        var result = service.findById(id);
        assertThat(result.getTenantId()).isEqualTo("test-scope");
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getFailedRecords()).isEqualTo(2);
        assertThat(result.getSuccessRecords()).isEqualTo(5);
        assertThat(result.getErrorLog()).isEqualTo("two rejected");
        assertThat(result.getCompletedAt()).isNotNull();
        assertThat(result.getVersion()).isGreaterThan(saved.getVersion());
        assertThatThrownBy(() -> service.findByJobNo("unknown")).isInstanceOf(DcException.class);
    }

    @Test
    void requiresReconciliationBeforeChangingLegacyRecordsOrEvents() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("3").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var db = new JdbcTemplate(config.getDataSource());
            db.update("INSERT INTO `import-exports`(id, status) VALUES(17, 'ACTIVE')");
            var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var schema = db.queryForMap("SHOW CREATE TABLE `import-exports`");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
            assertThat(db.queryForObject("SELECT status FROM `import-exports` WHERE id=17", String.class)).isEqualTo("ACTIVE");
            assertThat(db.queryForMap("SHOW CREATE TABLE `import-exports`")).isEqualTo(schema);
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);

            db.update("DELETE FROM `import-exports` WHERE id=17");
            db.execute("ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("outbox_events");
            assertThat(db.queryForList("SHOW COLUMNS FROM `import-exports` LIKE 'version'")).isEmpty();
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            db.execute("ALTER TABLE outbox_events DROP COLUMN lease_token");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("5");
            assertThat(db.queryForList("SHOW COLUMNS FROM `import-exports` LIKE 'version'")).hasSize(1);
        }
    }
}
