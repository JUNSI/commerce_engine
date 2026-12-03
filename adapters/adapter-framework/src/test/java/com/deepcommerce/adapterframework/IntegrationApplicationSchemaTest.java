package com.deepcommerce.adapterframework;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.Discrepancy;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.ReconciliationTask;
import org.flywaydb.core.Flyway;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Non-PSP transport persistence; no external connectors or business handlers run. */
@Testcontainers
class IntegrationApplicationSchemaTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("integration_schema_control");

    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void recreateEmptyCatalog() {
        dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS reconciliation_discrepancies");
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
    }

    private Flyway migrations(String target) {
        var prepared = new ApplicationMigrationComposer().prepare("integration", dataSource);
        // Prefix selection is test-only; all production readiness/catalog guards run first.
        return target.equals("latest") ? prepared : Flyway.configure()
                .configuration(prepared.getConfiguration()).target(target).load();
    }

    @Test
    void upgradeKeepsTransportAuditAndPreviousHistoryWithoutOtherApplicationTables() {
        assertEquals(2, migrations("2").migrate().migrationsExecuted);
        jdbc.update("""
                INSERT INTO message_audits(vendor,direction,biz_key,payload,status,created_at)
                VALUES ('delivery-fixture','IN','external-fixture','{"fixture":true}','PENDING_VERIFY',
                    '2026-01-02 09:31:17.123456')
                """);
        var audits = jdbc.queryForList("SELECT * FROM message_audits");
        var prefix = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");

        assertEquals(3, migrations("latest").migrate().migrationsExecuted);
        assertEquals(0, migrations("latest").migrate().migrationsExecuted);
        assertEquals(audits, jdbc.queryForList("SELECT * FROM message_audits"));
        assertEquals(prefix, jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank").subList(0, 2));
        assertEquals("integration", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_tasks", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_discrepancies", Integer.class));
        var tables = jdbc.queryForList("SHOW TABLES", String.class);
        assertTrue(List.of("field_mappings", "config_entries", "payments", "orders", "stocks", "reservations")
                .stream().noneMatch(tables::contains));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO reconciliation_discrepancies(task_id,biz_no) VALUES(123,'orphan fixture')"));
    }

    @Test
    void actualTransportEntitiesValidateAndRetainUnresolvedFacts() {
        assertEquals(5, migrations("latest").migrate().migrationsExecuted);
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.adapterframework.audit.domain.entity",
                "com.deepcommerce.adapterframework.reconciliation.domain.entity", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            var emf = factory.getObject();
            assertNotNull(emf);
            assertNotNull(emf.getMetamodel().entity(MessageAudit.class));
            try (var em = emf.createEntityManager()) {
                em.getTransaction().begin();
                var task = new ReconciliationTask();
                task.setTaskCode("TRANSPORT-FIXTURE");
                task.setVendor("delivery-fixture");
                task.setBizDate(LocalDate.of(2026, 1, 2));
                task.setStatus("PENDING");
                em.persist(task);

                var discrepancy = new Discrepancy();
                discrepancy.setTaskId(task.getId());
                discrepancy.setBizNo("EXTERNAL-FIXTURE");
                discrepancy.setPlatformAmount(new BigDecimal("12.34"));
                discrepancy.setStatus("OPEN");
                em.persist(discrepancy);
                em.getTransaction().commit();
                em.clear();

                var stored = em.find(Discrepancy.class, discrepancy.getId());
                assertEquals(task.getId(), stored.getTaskId());
                assertEquals(new BigDecimal("12.34"), stored.getPlatformAmount());
                assertNull(stored.getChannelAmount());
                assertNull(stored.getResolution());
                assertEquals("PENDING", em.find(ReconciliationTask.class, task.getId()).getStatus());
            }
        } finally {
            factory.destroy();
        }
    }
}
