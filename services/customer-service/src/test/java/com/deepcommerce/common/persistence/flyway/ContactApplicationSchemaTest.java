package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.customer.domain.entity.*;
import com.deepcommerce.address.domain.entity.Address;
import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Seven actual entities on one Commerce schema; no consent, crypto or delivery-service business claims. */
@Testcontainers
class ContactApplicationSchemaTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("commerce_contact_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationComposer composer;

    @BeforeEach void resetAndMigrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        composer = new ApplicationMigrationComposer(new ApplicationMigrationManifest(new ClassPathResource("contact-application-schema-fixture.yaml")));
        composer.migrate("commerce", dataSource);
    }

    @Test void allSevenActualEntitiesValidateAndRuntimeTablesStartEmpty() {
        var factory = factory();
        try {
            for (Class<?> type : List.of(Customer.class, CustomerAddress.class, CustomerConsent.class, CustomerPiiRecord.class, SocialBinding.class, Address.class, DeliveryMethod.class)) {
                assertNotNull(factory.getObject().getMetamodel().entity(type));
            }
            for (String table : List.of("customers", "customer_addresses", "customer_consents", "customer_pii_records", "social_bindings", "addresss", "deliverys")) {
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
            }
            assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
            assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()"
                    + " AND TABLE_NAME IN ('customers','customer_addresses','customer_consents','customer_pii_records','social_bindings','addresss','deliverys')"
                    + " AND COLUMN_NAME='version' AND IS_NULLABLE='NO' AND COLUMN_DEFAULT='0' AND DATA_TYPE='bigint'", Integer.class));
        } finally { factory.destroy(); }
    }

    @Test void customerRelationshipsUnknownConsentAndOpaquePiiRoundTripWithoutInventedFacts() {
        var factory = factory();
        try {
            var em = factory.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                Customer customer = new Customer(); customer.setCustomerNo("SCHEMA-CUSTOMER-1"); customer.setPhoneHash("fixture-hash");
                CustomerAddress address = new CustomerAddress(); address.setCustomer(customer); address.setDetail("fixture address");
                CustomerConsent consent = new CustomerConsent(); consent.setCustomer(customer); consent.setType("fixture-purpose");
                SocialBinding binding = new SocialBinding(); binding.setCustomer(customer); binding.setChannel("fixture-channel"); binding.setExternalId("fixture-external");
                customer.getAddresses().add(address); customer.getConsents().add(consent); customer.getSocialBindings().add(binding);
                em.persist(customer); em.flush();
                CustomerPiiRecord pii = new CustomerPiiRecord(); pii.setCustomerId(customer.getId()); pii.setCustomerNo(customer.getCustomerNo());
                pii.setEmailEncrypted("opaque-fixture-not-an-encryption-proof"); pii.setVaultRef("fixture-vault-reference");
                pii.setRetentionUntil(LocalDateTime.of(2027,1,1,0,0,0,123456000)); em.persist(pii);
                em.getTransaction().commit(); em.clear();
                Customer loaded = em.find(Customer.class, customer.getId());
                assertEquals(1, loaded.getAddresses().size()); assertEquals(customer.getId(), loaded.getAddresses().get(0).getCustomer().getId());
                assertNull(loaded.getConsents().get(0).getGranted());
                assertEquals("fixture-external", loaded.getSocialBindings().get(0).getExternalId());
                CustomerPiiRecord stored = em.find(CustomerPiiRecord.class, pii.getId());
                assertEquals(pii.getEmailEncrypted(), stored.getEmailEncrypted()); assertEquals(pii.getRetentionUntil(), stored.getRetentionUntil());
            } finally { if (em.getTransaction().isActive()) em.getTransaction().rollback(); em.close(); }
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT INTO customers(customer_no) VALUES('SCHEMA-CUSTOMER-1')"));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT INTO customers(customer_no,phone_hash) VALUES('OTHER-CUSTOMER','fixture-hash')"));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT INTO customer_consents(customer_id,type) VALUES(999999,'orphan fixture')"));
            var before = jdbc.queryForList("SELECT * FROM customers ORDER BY id");
            composer.migrate("commerce", dataSource);
            assertEquals(before, jdbc.queryForList("SELECT * FROM customers ORDER BY id"));
        } finally { factory.destroy(); }
    }

    @Test void addressCoordinatesAndDeliveryDecimalFeesPreserveActualMappings() {
        var factory = factory();
        try {
            var em = factory.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                Address address = new Address(); address.setAddressNo("SCHEMA-ADDRESS-1"); address.setCustomerId("external-customer-fixture");
                address.setRecipientName("fixture recipient"); address.setPhone("fixture-phone"); address.setProvince("fixture province");
                address.setCity("fixture city"); address.setStreet("fixture street"); address.setDetail("fixture detail");
                address.setLatitude(new BigDecimal("31.12345678")); address.setLongitude(new BigDecimal("121.12345678")); em.persist(address);
                DeliveryMethod method = new DeliveryMethod(); method.setMethodCode("SCHEMA-DELIVERY-1"); method.setName("fixture method");
                method.setProvider("fixture-provider"); method.setType("fixture-type"); method.setBaseFee(new BigDecimal("12.34"));
                method.setWeightFeeRate(new BigDecimal("0.1250")); method.setMaxWeightKg(new BigDecimal("99.50")); em.persist(method);
                em.getTransaction().commit(); em.clear();
                Address storedAddress = em.find(Address.class, address.getId());
                assertEquals(address.getLatitude(), storedAddress.getLatitude()); assertEquals(address.getLongitude(), storedAddress.getLongitude());
                assertEquals("external-customer-fixture", storedAddress.getCustomerId()); assertFalse(storedAddress.getVerified());
                DeliveryMethod storedMethod = em.find(DeliveryMethod.class, method.getId());
                assertEquals(new BigDecimal("12.34"), storedMethod.getBaseFee()); assertEquals(new BigDecimal("0.1250"), storedMethod.getWeightFeeRate());
                assertEquals(new BigDecimal("99.50"), storedMethod.getMaxWeightKg()); assertNull(storedMethod.getFreeThreshold());
            } finally { if (em.getTransaction().isActive()) em.getTransaction().rollback(); em.close(); }
            var addresses = jdbc.queryForList("SELECT * FROM addresss ORDER BY id"); var methods = jdbc.queryForList("SELECT * FROM deliverys ORDER BY id");
            composer.migrate("commerce", dataSource);
            assertEquals(addresses, jdbc.queryForList("SELECT * FROM addresss ORDER BY id")); assertEquals(methods, jdbc.queryForList("SELECT * FROM deliverys ORDER BY id"));
        } finally { factory.destroy(); }
    }

    @Test void technicalVersionStartsAtZeroRejectsNullAndDetectsStaleJpaUpdates() {
        var factory = factory();
        var first = factory.getObject().createEntityManager();
        var stale = factory.getObject().createEntityManager();
        try {
            first.getTransaction().begin();
            Customer customer = new Customer(); customer.setCustomerNo("VERSION-FIXTURE");
            first.persist(customer); first.getTransaction().commit();
            assertEquals(0L, customer.getVersion());
            Long id = customer.getId(); first.clear();
            Customer current = first.find(Customer.class, id);
            Customer outdated = stale.find(Customer.class, id);
            first.getTransaction().begin(); current.setName("first fixture update"); first.getTransaction().commit();
            assertEquals(1L, current.getVersion());
            stale.getTransaction().begin(); outdated.setName("stale fixture update");
            var conflict = assertThrows(jakarta.persistence.RollbackException.class, () -> stale.getTransaction().commit());
            Throwable cause = conflict;
            while (cause != null && !(cause instanceof jakarta.persistence.OptimisticLockException)) cause = cause.getCause();
            assertNotNull(cause, "failure must be the actual optimistic-lock conflict");
            assertEquals("first fixture update", jdbc.queryForObject("SELECT name FROM customers WHERE id=?", String.class, id));
            assertEquals(1L, jdbc.queryForObject("SELECT version FROM customers WHERE id=?", Long.class, id));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE customers SET version=NULL WHERE id=?", id));
        } finally {
            if (first.getTransaction().isActive()) first.getTransaction().rollback();
            if (stale.getTransaction().isActive()) stale.getTransaction().rollback();
            first.close(); stale.close(); factory.destroy();
        }
    }

    private LocalContainerEntityManagerFactoryBean factory() {
        var factory = new LocalContainerEntityManagerFactoryBean(); factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.customer.domain.entity", "com.deepcommerce.address.domain.entity", "com.deepcommerce.delivery.domain.entity",
                "com.deepcommerce.platform.idempotency", "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.dialect","org.hibernate.dialect.MySQLDialect",
                "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet(); return factory;
    }
}
