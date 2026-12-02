package com.deepcommerce.configuration;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.permission.Permission;
import com.deepcommerce.adminbff.domain.permission.Role;
import com.deepcommerce.adminbff.domain.permission.RolePermission;
import com.deepcommerce.configuration.domain.entity.ApprovalChain;
import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.ConfigHistory;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Validates Management-owned tables without enabling legacy governance or business APIs. */
@Testcontainers
class ManagementApplicationSchemaTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("management_schema_control");

    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void recreateEmptyCatalog() {
        dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS config_entry_ownership");
        jdbc.execute("DROP TABLE IF EXISTS role_permissions");
        jdbc.execute("DROP TABLE IF EXISTS approval_steps");
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
    }

    private Flyway migrations(String target) {
        var prepared = new ApplicationMigrationComposer().prepare("management", dataSource);
        // Prefix selection is test-only; all production readiness/catalog guards run first.
        return target.equals("latest") ? prepared : Flyway.configure()
                .configuration(prepared.getConfiguration()).target(target).load();
    }

    @Test
    void canonicalUpgradePreservesApprovalHistoryAndCreatesNoBusinessOrPermissionGrants() {
        assertEquals(2, migrations("2").migrate().migrationsExecuted);
        jdbc.update("""
                INSERT INTO approval_instances(instance_no,chain_code,target_type,target_id,initiator,status,
                  current_step,total_steps,started_at,sod_checked)
                VALUES ('APPROVAL-FIXTURE','CHAIN-FIXTURE','CONFIG','draft-fixture','author-fixture',
                  'PENDING',1,2,'2026-01-02 09:31:17.123456',0)
                """);
        Long instanceId = jdbc.queryForObject("SELECT id FROM approval_instances", Long.class);
        jdbc.update("INSERT INTO approval_steps(instance_id,step_order,role,status) VALUES(?,1,'fixture-reviewer','PENDING')", instanceId);
        var approvalBefore = jdbc.queryForList("SELECT * FROM approval_instances");
        var stepsBefore = jdbc.queryForList("SELECT * FROM approval_steps");
        var historyBefore = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");

        assertEquals(3, migrations("latest").migrate().migrationsExecuted);
        assertEquals(0, migrations("latest").migrate().migrationsExecuted);
        assertEquals(approvalBefore, jdbc.queryForList("SELECT * FROM approval_instances"));
        assertEquals(stepsBefore, jdbc.queryForList("SELECT * FROM approval_steps"));
        assertEquals(historyBefore, jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank").subList(0, 2));
        assertEquals("management", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        var tables = jdbc.queryForList("SHOW TABLES", String.class);
        for (String table : List.of("admin_audit_logs", "roles", "permissions", "role_permissions")) {
            assertTrue(tables.contains(table));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        }
        assertTrue(List.of("orders", "payments", "stocks", "approvals", "approval_history")
                .stream().noneMatch(tables::contains));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO role_permissions(role_id,permission_id) VALUES(99,99)"));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO approval_steps(instance_id,step_order,role,status) VALUES(?,1,'other','PENDING')", instanceId));
    }

    @Test
    void actualConfigurationApprovalAndAuditEntitiesValidateAndPersist() {
        assertEquals(5, migrations("latest").migrate().migrationsExecuted);
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.configuration.domain.entity", "com.deepcommerce.adminbff.domain.audit",
                "com.deepcommerce.adminbff.domain.permission", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            var emf = factory.getObject();
            assertNotNull(emf);
            for (Class<?> type : List.of(ConfigEntry.class, ConfigHistory.class, FeatureFlag.class, ComplianceRule.class,
                    ApprovalChain.class, ApprovalInstance.class, ApprovalStep.class, AuditLog.class, Role.class,
                    Permission.class, RolePermission.class)) {
                assertNotNull(emf.getMetamodel().entity(type));
            }
            try (var em = emf.createEntityManager()) {
                em.getTransaction().begin();
                var draft = new ConfigEntry();
                draft.setConfigKey("fixture.policy");
                draft.setConfigValue("opaque draft fixture");
                draft.setScope("fixture");
                em.persist(draft);

                var audit = new AuditLog();
                audit.setEntityType("CONFIG");
                audit.setEntityId("draft-fixture");
                audit.setAction("FIXTURE_CREATED");
                audit.setTraceId("management-test-trace");
                em.persist(audit);
                em.getTransaction().commit();
                em.clear();

                var stored = em.find(ConfigEntry.class, draft.getId());
                assertEquals("opaque draft fixture", stored.getConfigValue());
                assertEquals(0L, stored.getVersion());
                assertEquals("management-test-trace", em.find(AuditLog.class, audit.getId()).getTraceId());
            }
        } finally {
            factory.destroy();
        }
    }
}
