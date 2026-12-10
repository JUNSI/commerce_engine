package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.importexport.domain.entity.ImportJob;
import com.deepcommerce.retaildocument.domain.entity.RetailDocument;
import com.deepcommerce.scheduler.config.ShedLockConfig;
import com.deepcommerce.scheduler.domain.entity.JobExecutionRecord;
import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import net.javacrumbs.shedlock.core.LockConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Schema proof uses actual models and JDBC locks, never starts jobs or external operations. */
@Testcontainers
class OperationsApplicationSchemaTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("commerce_operations_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationComposer composer;

    @BeforeEach
    void resetAndMigrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
        composer = new ApplicationMigrationComposer(new ApplicationMigrationManifest(
                new ClassPathResource("operations-application-schema-fixture.yaml")));
        composer.migrate("commerce", dataSource);
    }

    @Test
    void fiveActualEntityMappingsValidateAndSixNewTablesHaveNoSeeds() {
        var factory = factory();
        try {
            for (Class<?> type : List.of(CareTicket.class, RetailDocument.class, ImportJob.class,
                    ScheduledJob.class, JobExecutionRecord.class)) {
                assertNotNull(factory.getObject().getMetamodel().entity(type));
            }
            for (String table : List.of("care_tickets", "retail-documents", "import-exports",
                    "scheduled_jobs", "job_execution_records", "shedlock")) {
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class), table);
            }
            assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
            assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS"
                    + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('care_tickets','retail-documents',"
                    + "'import-exports','scheduled_jobs','job_execution_records') AND COLUMN_NAME='version'"
                    + " AND IS_NULLABLE='NO' AND COLUMN_DEFAULT='0'", Integer.class));
        } finally {
            factory.destroy();
        }
    }

    @Test
    void requestsAndSchedulesRoundTripWithoutIssuingDocumentsOrExecutingJobs() {
        var factory = factory();
        try {
            var em = factory.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                var time = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 123456000);
                var ticket = new CareTicket();
                ticket.setTicketNo("SCHEMA-CARE");
                ticket.setOrderNo("EXTERNAL-ORDER-REF");
                ticket.setDescription("fixture request");
                em.persist(ticket);
                var document = new RetailDocument();
                document.setDocumentNo("SCHEMA-DOCUMENT");
                document.setDocumentType("FIXTURE");
                document.setOrderNo("EXTERNAL-ORDER-REF");
                document.setCustomerId("EXTERNAL-CUSTOMER-REF");
                document.setTotalAmount(new BigDecimal("1234.56"));
                document.setStatus("DRAFT");
                em.persist(document);
                var imported = new ImportJob();
                imported.setJobNo("SCHEMA-IMPORT");
                imported.setJobName("fixture import request");
                imported.setJobType("FIXTURE");
                imported.setEntityType("FIXTURE");
                imported.setScheduledAt(time);
                imported.setStatus("QUEUED");
                em.persist(imported);
                var job = new ScheduledJob();
                job.setJobName("fixture schedule");
                job.setJobType("FIXTURE");
                job.setNextRunAt(time);
                job.setPayload("{\"fixture\":true}");
                em.persist(job);
                var execution = new JobExecutionRecord();
                execution.setJobId(job.getId());
                execution.setBizDate(LocalDate.of(2026, 1, 2));
                execution.setJobName(job.getJobName());
                execution.setJobType(job.getJobType());
                em.persist(execution);
                em.getTransaction().commit();
                em.clear();

                var storedTicket = em.find(CareTicket.class, ticket.getId());
                assertNull(storedTicket.getRefundStatus());
                assertNull(storedTicket.getAssignedTo());
                var storedDocument = em.find(RetailDocument.class, document.getId());
                assertEquals(new BigDecimal("1234.56"), storedDocument.getTotalAmount());
                assertNull(storedDocument.getPrintedAt());
                assertNull(storedDocument.getEmailedAt());
                assertNull(storedDocument.getPdfUrl());
                var storedImport = em.find(ImportJob.class, imported.getId());
                assertEquals(time, storedImport.getScheduledAt());
                assertNull(storedImport.getTotalRecords());
                assertNull(storedImport.getCompletedAt());
                var storedJob = em.find(ScheduledJob.class, job.getId());
                assertEquals(time, storedJob.getNextRunAt());
                assertEquals(job.getPayload(), storedJob.getPayload());
                assertNull(storedJob.getLastRunAt());
                var storedExecution = em.find(JobExecutionRecord.class, execution.getId());
                assertEquals(job.getId(), storedExecution.getJobId());
                assertEquals(execution.getBizDate(), storedExecution.getBizDate());
                assertNull(storedExecution.getStartedAt());
                assertNull(storedExecution.getCompletedAt());
                for (var entity : List.of(storedTicket, storedDocument, storedImport, storedJob, storedExecution)) {
                    assertEquals(0L, entity.getVersion());
                }
                assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                        "INSERT INTO job_execution_records(biz_date,job_id,job_name,job_type,status) VALUES(?,?,?,?,?)",
                        execution.getBizDate(), job.getId(), "duplicate fixture", "FIXTURE", "PENDING"));
                assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                        "INSERT INTO `retail-documents`(document_no,document_type,order_no,customer_id,total_amount,currency,print_count,status)"
                                + " VALUES('SCHEMA-DOCUMENT','FIXTURE','fixture','fixture',1.23,'CNY',0,'DRAFT')"));
                assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                        "INSERT INTO `import-exports`(job_no,job_name,job_type,entity_type,file_format,success_records,failed_records,status)"
                                + " VALUES('SCHEMA-IMPORT','fixture','FIXTURE','FIXTURE','csv',0,0,'QUEUED')"));
            } finally {
                if (em.getTransaction().isActive()) em.getTransaction().rollback();
                em.close();
            }
            var documents = jdbc.queryForList("SELECT * FROM `retail-documents`");
            var jobs = jdbc.queryForList("SELECT * FROM scheduled_jobs");
            composer.migrate("commerce", dataSource);
            assertEquals(documents, jdbc.queryForList("SELECT * FROM `retail-documents`"));
            assertEquals(jobs, jdbc.queryForList("SELECT * FROM scheduled_jobs"));
        } finally {
            factory.destroy();
        }
    }

    @Test
    void actualDatabaseTimeLockProviderExcludesContendersAndReleasesTheLock() {
        var provider = new ShedLockConfig().lockProvider(dataSource);
        var contender = new ShedLockConfig().lockProvider(dataSource);
        var configuration = new LockConfiguration(Instant.now(), "schema-lock-fixture", Duration.ofMinutes(10), Duration.ZERO);
        var first = provider.lock(configuration).orElseThrow();
        try {
            assertTrue(contender.lock(configuration).isEmpty());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM shedlock WHERE name='schema-lock-fixture'", Integer.class));
        } finally {
            first.unlock();
        }
        var second = contender.lock(configuration).orElseThrow();
        second.unlock();
    }

    private LocalContainerEntityManagerFactoryBean factory() {
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.care.domain.entity", "com.deepcommerce.retaildocument.domain.entity",
                "com.deepcommerce.importexport.domain.entity", "com.deepcommerce.scheduler.domain.entity",
                "com.deepcommerce.platform.idempotency", "com.deepcommerce.platform.outbox",
                "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        return factory;
    }
}
