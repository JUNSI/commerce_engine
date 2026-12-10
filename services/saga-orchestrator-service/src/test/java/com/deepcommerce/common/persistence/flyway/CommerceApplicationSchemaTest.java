package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.inventory.domain.entity.*;
import com.deepcommerce.compliance.domain.entity.*;
import com.deepcommerce.detection.domain.entity.*;
import com.deepcommerce.referential.domain.entity.*;
import com.deepcommerce.saga.domain.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.Type;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Production ownership source + all current Commerce entities. No component/service or external calls. */
@Testcontainers
class CommerceApplicationSchemaTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("commerce_full_schema_fixture");
    private static final Set<Class<?>> EXPECTED_ENTITIES = Set.of(
            com.deepcommerce.address.domain.entity.Address.class,
            com.deepcommerce.campaign.domain.entity.Campaign.class,
            com.deepcommerce.care.domain.entity.CareTicket.class,
            com.deepcommerce.cart.domain.entity.Cart.class,
            com.deepcommerce.cart.domain.entity.CartItem.class,
            com.deepcommerce.catalog.domain.entity.Product.class,
            com.deepcommerce.compliance.domain.entity.BlacklistEntry.class,
            com.deepcommerce.compliance.domain.entity.ComplianceCheck.class,
            com.deepcommerce.compliance.domain.entity.ComplianceRule.class,
            com.deepcommerce.customer.domain.entity.Customer.class,
            com.deepcommerce.customer.domain.entity.CustomerAddress.class,
            com.deepcommerce.customer.domain.entity.CustomerConsent.class,
            com.deepcommerce.customer.domain.entity.CustomerPiiRecord.class,
            com.deepcommerce.customer.domain.entity.SocialBinding.class,
            com.deepcommerce.delivery.domain.entity.DeliveryMethod.class,
            com.deepcommerce.detection.domain.entity.DetectionRule.class,
            com.deepcommerce.detection.domain.entity.DeviceFingerprint.class,
            com.deepcommerce.detection.domain.entity.RiskCheck.class,
            com.deepcommerce.detection.domain.entity.WhitelistEntry.class,
            com.deepcommerce.fapiao.domain.entity.Fapiao.class,
            com.deepcommerce.importexport.domain.entity.ImportJob.class,
            com.deepcommerce.inventory.domain.entity.BackInStockRegistration.class,
            com.deepcommerce.inventory.domain.entity.Reservation.class,
            com.deepcommerce.inventory.domain.entity.Stock.class,
            com.deepcommerce.notification.domain.entity.Notification.class,
            com.deepcommerce.notification.domain.entity.NotificationTemplate.class,
            com.deepcommerce.order.domain.entity.Order.class,
            com.deepcommerce.order.domain.entity.OrderIdempotencyRecord.class,
            com.deepcommerce.order.domain.entity.OrderItem.class,
            com.deepcommerce.platform.consumer.ConsumedEvent.class,
            com.deepcommerce.platform.dlq.DeadLetterEvent.class,
            com.deepcommerce.platform.idempotency.IdempotencyRecord.class,
            com.deepcommerce.platform.outbox.OutboxEvent.class,
            com.deepcommerce.referential.domain.entity.CodeItem.class,
            com.deepcommerce.referential.domain.entity.CodeTable.class,
            com.deepcommerce.referential.domain.entity.Reference.class,
            com.deepcommerce.referential.domain.entity.ReferentialEntry.class,
            com.deepcommerce.retaildocument.domain.entity.RetailDocument.class,
            com.deepcommerce.saga.domain.SagaDefinitionEntity.class,
            com.deepcommerce.saga.domain.SagaInstance.class,
            com.deepcommerce.saga.domain.SagaStep.class,
            com.deepcommerce.scheduler.domain.entity.JobExecutionRecord.class,
            com.deepcommerce.scheduler.domain.entity.ScheduledJob.class,
            com.deepcommerce.store.domain.entity.Store.class,
            com.deepcommerce.subscription.domain.entity.Subscription.class);
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private final ApplicationMigrationManifest manifest = new ApplicationMigrationManifest();
    private final ApplicationMigrationComposer composer = new ApplicationMigrationComposer();

    @BeforeEach
    void resetAndMigrateProductionChain() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items",
                "order_line_stock_snapshot", "cart_ownership", "order_ownership", "saga_instance_ownership")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
        composer.migrate("commerce", dataSource);
    }

    @Test
    void allFortyOneDomainAndFourPlatformEntityMappingsValidateTogether() {
        assertTrue(manifest.missingMigrationModules("commerce").isEmpty());
        assertEquals(20, manifest.application("commerce").domainModules().size());
        assertEquals(45, EXPECTED_ENTITIES.size());
        var factory = factory();
        try {
            assertEquals(EXPECTED_ENTITIES, factory.getObject().getMetamodel().getEntities().stream()
                    .map(Type::getJavaType).collect(Collectors.toSet()));
            var tables = Set.copyOf(jdbc.queryForList("SHOW TABLES", String.class));
            assertEquals(manifest.tablesAtVersion("commerce", 36), tables);
            for (String table : tables) {
                if (!table.equals("ce_schema_history") && !table.equals("ce_schema_owner")) {
                    assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class), table);
                }
            }
            assertEquals("commerce", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
            assertEquals("application", jdbc.queryForObject("SELECT scope FROM ce_schema_owner", String.class));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_owner", Integer.class));
            assertEquals(36, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
            var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
            composer.migrate(manifest.ownerForRole("commerce-worker"), dataSource);
            assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank"));
        } finally {
            factory.destroy();
        }
    }

    @Test
    void inventoryProjectionAndReceiptFieldsPersistWithoutLocalAllocation() {
        inTransaction(em -> {
            var stock = new Stock();
            stock.setSkuId("EXTERNAL-SKU-FIXTURE");
            stock.setChannelId("FIXTURE");
            stock.setAvailable(17);
            stock.setReserved(2);
            stock.setConfirmed(1);
            em.persist(stock);
            var receipt = new Reservation();
            receipt.setReservationNo("EXTERNAL-RECEIPT-FIXTURE");
            receipt.setSku(stock.getSkuId());
            receipt.setQuantity(2);
            receipt.setSource("EXTERNAL-FIXTURE");
            receipt.setOrderId("EXTERNAL-ORDER-REF");
            receipt.setStatus("UNKNOWN");
            receipt.setExpireAt(LocalDateTime.of(2027, 1, 2, 3, 4, 5, 123456000));
            em.persist(receipt);
            var request = new BackInStockRegistration();
            request.setSku(stock.getSkuId());
            request.setCustomerExternalId("EXTERNAL-CUSTOMER-REF");
            request.setStatus("REQUESTED");
            em.persist(request);
            em.flush();
            em.clear();
            var storedStock = em.find(Stock.class, stock.getId());
            assertEquals(17, storedStock.getAvailable());
            assertEquals(2, storedStock.getReserved());
            assertNull(storedStock.getWarehouseCode());
            var storedReceipt = em.find(Reservation.class, receipt.getId());
            assertEquals("UNKNOWN", storedReceipt.getStatus());
            assertEquals(receipt.getExpireAt(), storedReceipt.getExpireAt());
            assertEquals(receipt.getOrderId(), storedReceipt.getOrderId());
            assertNull(em.find(BackInStockRegistration.class, request.getId()).getEmail());
            for (var entity : List.of(storedStock, storedReceipt, em.find(BackInStockRegistration.class, request.getId()))) {
                assertEquals(0L, entity.getVersion());
            }
        });
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO reservations(reservation_no,sku,quantity,status) VALUES('EXTERNAL-RECEIPT-FIXTURE','fixture',1,'UNKNOWN')"));
    }

    @Test
    void complianceAndRiskKeepUnknownDecisionsAndInactivePhysicalDefinitions() {
        inTransaction(em -> {
            var rule = new ComplianceRule();
            rule.setRuleCode("SCHEMA-COMPLIANCE-RULE");
            rule.setActive(false);
            em.persist(rule);
            var blacklist = new BlacklistEntry();
            blacklist.setType("FIXTURE");
            blacklist.setValue("fixture-value");
            em.persist(blacklist);
            var check = new ComplianceCheck();
            check.setCheckNo("SCHEMA-COMPLIANCE-CHECK");
            check.setRuleId("EXTERNAL-RELEASE-REF");
            check.setRuleVersion("fixture-v1");
            em.persist(check);
            var detection = new DetectionRule();
            detection.setName("inactive fixture");
            detection.setActive(false);
            em.persist(detection);
            var whitelist = new WhitelistEntry();
            whitelist.setType("FIXTURE");
            whitelist.setValue("fixture-value");
            em.persist(whitelist);
            var fingerprint = new DeviceFingerprint();
            fingerprint.setFingerprint("opaque-device-fixture");
            em.persist(fingerprint);
            var risk = new RiskCheck();
            risk.setCheckNo("SCHEMA-RISK-CHECK");
            risk.setOrderId("EXTERNAL-ORDER-REF");
            em.persist(risk);
            em.flush();
            em.clear();
            assertFalse(em.find(ComplianceRule.class, rule.getId()).getActive());
            assertNull(em.find(BlacklistEntry.class, blacklist.getId()).getExpiryAt());
            var storedCheck = em.find(ComplianceCheck.class, check.getId());
            assertNull(storedCheck.getPassed());
            assertEquals("fixture-v1", storedCheck.getRuleVersion());
            assertFalse(em.find(DetectionRule.class, detection.getId()).getActive());
            assertEquals("fixture-value", em.find(WhitelistEntry.class, whitelist.getId()).getValue());
            assertNull(em.find(DeviceFingerprint.class, fingerprint.getId()).getTrustLevel());
            var storedRisk = em.find(RiskCheck.class, risk.getId());
            assertNull(storedRisk.getDecision());
            assertNull(storedRisk.getRiskScore());
        });
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO compliance_checks(check_no) VALUES('SCHEMA-COMPLIANCE-CHECK')"));
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO compliance_rules(rule_code) VALUES('SCHEMA-COMPLIANCE-RULE')"));
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO risk_checks(check_no) VALUES('SCHEMA-RISK-CHECK')"));
    }

    @Test
    void referentialCompatibilityPreservesContentDatesAndStringReferences() {
        inTransaction(em -> {
            var table = new CodeTable();
            table.setTableCode("SCHEMA-CODE-TABLE");
            table.setDescription("fixture description");
            table.setActive(false);
            table.setEffectiveFrom(LocalDate.of(2026, 1, 2));
            em.persist(table);
            var item = new CodeItem();
            item.setTableCode(table.getTableCode());
            item.setItemCode("FIXTURE-ITEM");
            item.setItemValue("保留的文本-fixture");
            item.setLocale("zh_CN");
            item.setActive(false);
            em.persist(item);
            var entry = new ReferentialEntry();
            entry.setCategory("fixture");
            entry.setCode("external-code-fixture");
            entry.setValue("opaque-content-fixture");
            em.persist(entry);
            var reference = new Reference();
            em.persist(reference);
            em.flush();
            em.clear();
            var storedTable = em.find(CodeTable.class, table.getId());
            assertEquals(table.getEffectiveFrom(), storedTable.getEffectiveFrom());
            assertNull(storedTable.getEffectiveTo());
            assertFalse(storedTable.isActive());
            var storedItem = em.find(CodeItem.class, item.getId());
            assertEquals("保留的文本-fixture", storedItem.getItemValue());
            assertEquals(storedTable.getTableCode(), storedItem.getTableCode());
            assertFalse(storedItem.isActive());
            assertEquals(entry.getValue(), em.find(ReferentialEntry.class, entry.getId()).getValue());
            assertNotNull(em.find(Reference.class, reference.getId()));
        });
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO code_tables(table_code,description,active) VALUES('SCHEMA-CODE-TABLE','duplicate fixture',0)"));
    }

    @Test
    void sagaCompatibilityRetainsPendingStepsAndItsDistinctContentVersion() {
        inTransaction(em -> {
            var definition = new SagaDefinitionEntity();
            definition.setSagaType("SCHEMA-SAGA-DEFINITION");
            definition.setYamlContent("fixture: true\n");
            definition.setVersion(9);
            definition.setActive(false);
            em.persist(definition);
            var instance = new SagaInstance();
            instance.setSagaType(definition.getSagaType());
            instance.setSagaKey("SCHEMA-SAGA-INSTANCE");
            instance.setStatus("PENDING");
            instance.setDryRun(true);
            instance.setPayload("{\"fixture\":true}");
            em.persist(instance);
            var step = new SagaStep();
            step.setSagaInstanceId(instance.getId());
            step.setStepName("fixture pending step");
            step.setStepOrder(0);
            step.setCompensated(null);
            em.persist(step);
            em.flush();
            em.clear();
            var storedDefinition = em.find(SagaDefinitionEntity.class, definition.getId());
            assertEquals(9, storedDefinition.getVersion());
            assertEquals(definition.getYamlContent(), storedDefinition.getYamlContent());
            assertFalse(storedDefinition.getActive());
            var storedInstance = em.find(SagaInstance.class, instance.getId());
            assertEquals("PENDING", storedInstance.getStatus());
            assertTrue(storedInstance.getDryRun());
            assertNull(storedInstance.getCompletedAt());
            var storedStep = em.find(SagaStep.class, step.getId());
            assertEquals(storedInstance.getId(), storedStep.getSagaInstanceId());
            assertNull(storedStep.getCompensated());
            assertNull(storedStep.getStatus());
            assertNull(storedStep.getEndedAt());
            assertEquals(0L, storedStep.getVersion());
        });
        assertEquals("int", jdbc.queryForObject("SELECT DATA_TYPE FROM information_schema.COLUMNS"
                + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='saga_definitions' AND COLUMN_NAME='version'", String.class));
        jdbc.update("UPDATE saga_definitions SET version=NULL WHERE saga_type='SCHEMA-SAGA-DEFINITION'");
        assertNull(jdbc.queryForObject("SELECT version FROM saga_definitions", Integer.class));
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO saga_definitions(saga_type,yaml_content) VALUES('SCHEMA-SAGA-DEFINITION','fixture: true')"));
        assertThrows(DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO saga_instances(saga_type,saga_key,status) VALUES('fixture','SCHEMA-SAGA-INSTANCE','PENDING')"));
    }

    private void inTransaction(Consumer<EntityManager> check) {
        var factory = factory();
        var em = factory.getObject().createEntityManager();
        try {
            em.getTransaction().begin();
            check.accept(em);
            em.getTransaction().commit();
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
            factory.destroy();
        }
    }

    private LocalContainerEntityManagerFactoryBean factory() {
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan(EXPECTED_ENTITIES.stream().map(Class::getPackageName).distinct().toArray(String[]::new));
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        return factory;
    }
}
