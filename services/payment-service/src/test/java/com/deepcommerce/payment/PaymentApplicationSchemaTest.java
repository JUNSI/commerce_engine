package com.deepcommerce.payment;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.entity.PaymentRule;
import com.deepcommerce.payment.domain.entity.ReconciliationRecord;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** SQL/entity compatibility only: no PSP calls, legacy adoption or application enablement. */
@Testcontainers
class PaymentApplicationSchemaTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("payment_application_schema");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyDisposableCatalog() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS refund_ownership");
        jdbc.execute("DROP TABLE IF EXISTS payment_ownership");
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
    }

    private Flyway sqlChain() {
        return sqlConfiguration().load();
    }

    private org.flywaydb.core.api.configuration.FluentConfiguration sqlConfiguration() {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/ce-application/payment")
                .table("ce_schema_history").baselineOnMigrate(false).cleanDisabled(true)
                .validateOnMigrate(true).outOfOrder(false).failOnMissingLocations(true)
                .placeholders(Map.of("ce_application_owner", "payment", "ce_schema_scope", "application"));
    }

    @Test
    void emptyInitializationAndRepeatPreserveHistoryAndApplicationOwnership() {
        var flyway = sqlChain();
        assertEquals(7, flyway.migrate().migrationsExecuted);
        assertEquals("payment", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        var before = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_owner", Integer.class));
    }

    @Test
    void platformPrefixUpgradePreservesPendingEventsAndExistingHistory() {
        var prefix = sqlConfiguration().target("1").load();
        assertEquals(1, prefix.migrate().migrationsExecuted);
        jdbc.update("INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload) VALUES('fixture','41','fixture.pending','{\"amount\":12.34}')");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        assertEquals(6, sqlChain().migrate().migrationsExecuted);
        var after = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        assertEquals(history, after.subList(0, history.size()));
        assertEquals("{\"amount\":12.34}", jdbc.queryForObject("SELECT payload FROM outbox_events WHERE aggregate_id='41'", String.class));
        assertNull(jdbc.queryForObject("SELECT processed_at FROM outbox_events WHERE aggregate_id='41'", java.sql.Timestamp.class));
        assertEquals(0, sqlChain().migrate().migrationsExecuted);
    }

    @Test
    void priorPrefixEnforcesItsGlobalPaymentAndRefundKeysWithoutLosingMoney() {
        sqlConfiguration().target("5").load().migrate();
        jdbc.update("INSERT INTO payments(payment_no,amount,currency,status,idempotency_key) VALUES('PAY-UNIQUE',1234.56,'CNY','PENDING','COMMAND-UNIQUE')");
        long paymentId = jdbc.queryForObject("SELECT id FROM payments WHERE payment_no='PAY-UNIQUE'", Long.class);
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () ->
                jdbc.update("INSERT INTO payments(payment_no,amount,currency,status,idempotency_key) VALUES('OTHER-PAY',12.34,'CNY','PENDING','COMMAND-UNIQUE')"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () ->
                jdbc.update("INSERT INTO payments(payment_no,amount,currency,status) VALUES('PAY-UNIQUE',12.34,'CNY','PENDING')"));
        jdbc.update("INSERT INTO refunds(payment_id,refund_no,amount,currency,status) VALUES(?,'REFUND-UNIQUE',12.34,'CNY','PENDING')", paymentId);
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () ->
                jdbc.update("INSERT INTO refunds(payment_id,refund_no,amount,currency,status) VALUES(?,'REFUND-UNIQUE',1.23,'CNY','PENDING')", paymentId));
        assertEquals(new BigDecimal("1234.56"), jdbc.queryForObject("SELECT SUM(amount) FROM payments", BigDecimal.class));
        assertEquals(new BigDecimal("12.34"), jdbc.queryForObject("SELECT SUM(amount) FROM refunds WHERE payment_id=?", BigDecimal.class, paymentId));
    }

    @Test
    void actualEntitiesValidateAndRoundTripPaymentRefundAndReconciliationAmounts() {
        sqlChain().migrate();
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.payment.domain.entity", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq",
                "com.deepcommerce.adapterframework.audit.domain.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            var emf = factory.getObject();
            assertNotNull(emf);
            try (var em = emf.createEntityManager()) {
                em.getTransaction().begin();
                var payment = new Payment();
                payment.setPaymentNo("SCHEMA-PAYMENT-1");
                payment.setOrderNo("SCHEMA-ORDER-1");
                payment.setAmount(new BigDecimal("1234.56"));
                payment.setCurrency("CNY");
                payment.setStatus("PENDING");
                payment.setIdempotencyKey("schema-payment-command-1");
                em.persist(payment);
                var refund = new Refund();
                refund.setPaymentId(payment.getId());
                refund.setRefundNo("SCHEMA-REFUND-1");
                refund.setAmount(new BigDecimal("12.34"));
                refund.setCurrency("CNY");
                refund.setStatus("PENDING");
                em.persist(refund);
                var rule = new PaymentRule();
                rule.setStoreCode("SCHEMA-STORE");
                rule.setActive(false);
                em.persist(rule);
                var reconciliation = new ReconciliationRecord();
                reconciliation.setPaymentNo(payment.getPaymentNo());
                reconciliation.setPlatformAmount(new BigDecimal("1234.56"));
                reconciliation.setChannelAmount(new BigDecimal("1234.55"));
                reconciliation.setDiffAmount(new BigDecimal("0.01"));
                reconciliation.setStatus("PENDING");
                em.persist(reconciliation);
                var audit = new MessageAudit();
                audit.setVendor("wechat");
                audit.setDirection("IN");
                audit.setBizKey(payment.getPaymentNo());
                audit.setPayload("{\"schemaFixture\":true}");
                audit.setStatus("PENDING_VERIFY");
                em.persist(audit);
                em.getTransaction().commit();
                em.clear();
                assertEquals(new BigDecimal("1234.56"), em.find(Payment.class, payment.getId()).getAmount());
                var storedRefund = em.find(Refund.class, refund.getId());
                assertEquals(payment.getId(), storedRefund.getPaymentId());
                assertEquals(new BigDecimal("12.34"), storedRefund.getAmount());
                assertEquals(new BigDecimal("0.01"), em.find(ReconciliationRecord.class, reconciliation.getId()).getDiffAmount());
                assertFalse(em.find(PaymentRule.class, rule.getId()).isActive());
                assertEquals("{\"schemaFixture\":true}", em.find(MessageAudit.class, audit.getId()).getPayload());
            }
        } finally {
            factory.destroy();
        }
    }

    @Test
    void nonemptyLegacyCatalogRequiresAnExplicitAdoptionMapping() {
        jdbc.execute("CREATE TABLE legacy_payment_source (id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO legacy_payment_source VALUES(41)");
        assertThrows(org.flywaydb.core.api.FlywayException.class, () -> sqlChain().migrate());
        assertEquals(41L, jdbc.queryForObject("SELECT id FROM legacy_payment_source", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='payments'", Integer.class));
    }
}
