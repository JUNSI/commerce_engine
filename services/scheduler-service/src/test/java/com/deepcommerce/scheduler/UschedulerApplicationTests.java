package com.deepcommerce.scheduler;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.scheduler.application.service.ScheduledJobService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
class UschedulerApplicationTests extends AbstractIntegrationTest {
    @Autowired SchedulerMigrationGuard guard;
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired ScheduledJobService jobs;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("6");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void manualExecutionPersistsAuditAndOutboxTogether() {
        var job = jobs.create("manual", "TEST", null, LocalDateTime.now().plusDays(1), "{}", null);
        var id = job.getId();
        var execution = jobs.triggerManually(id, "test-worker");
        assertThat(jobs.findById(id).getStatus()).isEqualTo("COMPLETED");
        assertThat(jobs.listExecutions(id)).singleElement().satisfies(record -> {
            assertThat(record.getId()).isEqualTo(execution);
            assertThat(record.getTriggeredBy()).isEqualTo("test-worker");
            assertThat(record.getStatus()).isEqualTo("COMPLETED");
            assertThat(record.getCompletedAt()).isNotNull();
        });
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='scheduler'
                AND aggregate_id=? AND destination='scheduler.jobs' AND payload='{}'
                """, Integer.class, id.toString())).isOne();
    }

    @Test
    void cancelledJobCannotExecute() {
        var job = jobs.create("cancel", "TEST", null, LocalDateTime.now().plusDays(1), "{}", 1);
        var id = job.getId();
        jobs.cancel(id);
        assertThat(jobs.listByStatus("CANCELLED")).extracting("id").contains(id);
        assertThatThrownBy(() -> jobs.triggerManually(id, "test-worker")).isInstanceOf(IllegalStateException.class);
        assertThat(jobs.listExecutions(id)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='scheduler' AND aggregate_id=?
                """, Integer.class, id.toString())).isZero();
        jobs.delete(id);
        assertThatThrownBy(() -> jobs.findById(id)).isInstanceOf(DcException.class);
    }

    @Test
    void preservesV4ExecutionsAndRejectsConflictsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("4").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var db = new JdbcTemplate(config.getDataSource());
            db.update("INSERT INTO schedulers(id,status) VALUES (8,'ACTIVE')");
            db.update("""
                    INSERT INTO job_execution_records(biz_date,job_id,job_name,job_type,status)
                    VALUES ('2025-02-01',31,'legacy','TEST','COMPLETED')
                    """);
            db.execute("ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)");
            var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = db.queryForMap("SHOW CREATE TABLE job_execution_records");
            assertThatThrownBy(() -> guard.migrate(upgrade)).isInstanceOf(IllegalStateException.class);
            assertThat(db.queryForList("SHOW TABLES LIKE 'scheduled_jobs'")).isEmpty();
            assertThat(db.queryForMap("SHOW CREATE TABLE job_execution_records")).isEqualTo(definition);
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            db.execute("ALTER TABLE outbox_events DROP COLUMN lease_token");
            db.update("UPDATE flyway_schema_history SET script='V3__scheduler_framework.sql' WHERE version='3'");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown Scheduler V3");
            db.update("UPDATE flyway_schema_history SET script='V3__platform_enhancements.sql' WHERE version='3'");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().pending()).isEmpty();
            assertThat(db.queryForObject("SELECT status FROM schedulers WHERE id=8", String.class)).isEqualTo("ACTIVE");
            assertThat(db.queryForObject("""
                    SELECT COUNT(*) FROM job_execution_records WHERE job_id=31 AND status='COMPLETED'
                    AND version=0 AND biz_date='2025-02-01'
                    """, Integer.class)).isOne();
        }
    }
}
