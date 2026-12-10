package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Test-scope composition and production-scope guards share the same complete Commerce SQL chain. */
@Testcontainers
class ApplicationMigrationCompositionTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("application_composition_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationManifest fixture;
    private ApplicationMigrationComposer composer;

    @BeforeEach
    void resetDisposableDatabase() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : tables()) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        fixture = new ApplicationMigrationManifest(new ClassPathResource("application-composition-fixture.yaml"));
        composer = new ApplicationMigrationComposer(fixture);
    }

    @Test
    void commerceApiAndWorkerUseOneOwnerHistoryAndPlatformSet() {
        composer.migrate(fixture.ownerForRole("commerce-api"), dataSource);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_owner", Integer.class));
        assertEquals("commerce", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals("composition-test", jdbc.queryForObject("SELECT scope FROM ce_schema_owner", String.class));
        assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history WHERE script='V1__application_platform.sql'", Integer.class));
        jdbc.update("INSERT INTO stores(id,status,name) VALUES(101,'ACTIVE','fixture-store')");
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES(201,'FIXTURE-201','WEB','DRAFT',123.45,'CNY')");
        var before = snapshot();
        composer.migrate(fixture.ownerForRole("commerce-worker"), dataSource);
        assertEquals(before, snapshot());
        assertFalse(tables().contains("flyway_schema_history"));
    }

    @Test
    void storeAndOrderStepsPreserveTheExistingApplicationPlatformRows() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("1").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO outbox_events(id,aggregate_type,aggregate_id,event_type,payload)"
                + " VALUES(71,'Order','201','fixture.created','{\"fixture\":true}')");
        jdbc.update("INSERT INTO consumed_events(id,event_id,event_type,handler_name) VALUES(72,'event-72','fixture.created','fixture-handler')");
        var outbox = jdbc.queryForList("SELECT * FROM outbox_events");
        var consumed = jdbc.queryForList("SELECT * FROM consumed_events");
        composer.migrate("commerce", dataSource);
        assertEquals(outbox, jdbc.queryForList("SELECT " + String.join(",", outbox.get(0).keySet()) + " FROM outbox_events"));
        assertEquals(consumed, jdbc.queryForList("SELECT " + String.join(",", consumed.get(0).keySet()) + " FROM consumed_events"));
        assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        assertTrue(tables().containsAll(List.of("stores", "orders", "order_items", "order_idempotency", "products")));
    }

    @Test
    void catalogIncrementPreservesExistingStoreOrderMoneyAndHistoryPrefix() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("3").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO stores(id,status,name) VALUES(101,'ACTIVE','existing fixture store')");
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency,version)"
                + " VALUES(201,'EXISTING-201','WEB','CONFIRMED',1234.56,'CNY',11)");
        jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,price_snapshot,line_total,currency,stock_hold_id)"
                + " VALUES(202,201,1,'EXISTING-SKU',2,617.28,1234.56,'CNY','OMS-REFERENCE-FIXTURE')");
        var stores = jdbc.queryForList("SELECT * FROM stores ORDER BY id");
        var orders = jdbc.queryForList("SELECT * FROM orders ORDER BY id");
        var items = jdbc.queryForList("SELECT * FROM order_items ORDER BY id");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        composer.migrate("commerce", dataSource);
        assertEquals(stores, jdbc.queryForList("SELECT * FROM stores ORDER BY id"));
        assertEquals(orders, jdbc.queryForList("SELECT * FROM orders ORDER BY id"));
        assertEquals(items, jdbc.queryForList("SELECT * FROM order_items ORDER BY id"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE version IN ('1','2','3') ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class));
        assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void contactBatchPreservesCartProductAndExistingApplicationHistory() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("5").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO products(id,sku,name,price) VALUES(71,'PRODUCT-FIXTURE','existing fixture',1234.56)");
        jdbc.update("INSERT INTO carts(id,cart_no,total_amount,customer_id) VALUES(72,'CART-FIXTURE','1234.5600','EXTERNAL-CUSTOMER-REF')");
        jdbc.update("INSERT INTO cart_items(id,cart_id,unit_price_amount,stock_hold_id) VALUES(73,72,'617.2800','OMS-REF-FIXTURE')");
        var products = jdbc.queryForList("SELECT * FROM products");
        var carts = jdbc.queryForList("SELECT * FROM carts");
        var items = jdbc.queryForList("SELECT * FROM cart_items");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        composer.migrate("commerce", dataSource);
        assertEquals(products, jdbc.queryForList("SELECT * FROM products"));
        assertEquals(carts, jdbc.queryForList("SELECT * FROM carts"));
        assertEquals(items, jdbc.queryForList("SELECT * FROM cart_items"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE version IN ('1','2','3','4','5') ORDER BY installed_rank"));
        for (String table : List.of("customers", "customer_addresses", "customer_consents", "customer_pii_records", "social_bindings", "addresss", "deliverys")) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        }
    }

    @Test
    void engagementBatchPreservesContactFactsAndEightRecordedMigrations() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("8").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO customers(id,customer_no,name_enc,version) VALUES(81,'EXISTING-CUSTOMER','opaque-ciphertext-fixture',7)");
        jdbc.update("INSERT INTO customer_consents(id,customer_id,type,granted) VALUES(82,81,'FIXTURE',NULL)");
        jdbc.update("INSERT INTO customer_addresses(id,customer_id,latitude,longitude) VALUES(83,81,31.2304,121.4737)");
        jdbc.update("INSERT INTO social_bindings(id,customer_id,external_id) VALUES(84,81,'EXTERNAL-IDENTITY-REF')");
        jdbc.update("INSERT INTO customer_pii_records(id,customer_id,customer_no,mobile_encrypted,retention_until)"
                + " VALUES(85,81,'EXISTING-CUSTOMER','opaque-mobile-fixture','2027-01-02 03:04:05.123456')");
        jdbc.update("INSERT INTO deliverys(id,base_fee,cod_supported,country_code,express,pickup_supported,sort_order,weight_fee_rate,status,type,method_code,provider,name)"
                + " VALUES(86,12.34,0,'CN',0,0,1,0.1234,'INACTIVE','FIXTURE','EXISTING-METHOD','FIXTURE','existing fixture')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        composer.migrate("commerce", dataSource);

        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=8 ORDER BY installed_rank"));
        assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        for (String table : List.of("campaigns", "subscriptions", "fapiaos", "notifications", "notification_templates")) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class), table);
        }
    }

    @Test
    void operationsBatchPreservesUnissuedInvoiceAndUnsentMessageFacts() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("12").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO fapiaos(id,fapiao_no,order_no,customer_id,type,title,amount,provider,status)"
                + " VALUES(91,'EXISTING-FAPIAO','EXTERNAL-ORDER-REF','EXTERNAL-CUSTOMER-REF','FIXTURE','fixture request',1234.56,'FIXTURE','PENDING')");
        jdbc.update("INSERT INTO notifications(id,notification_no,channel,recipient,retry_count,max_retries,status)"
                + " VALUES(92,'EXISTING-NOTIFICATION','FIXTURE','fixture-recipient',0,3,'QUEUED')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        composer.migrate("commerce", dataSource);

        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=12 ORDER BY installed_rank"));
        assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        for (String table : List.of("care_tickets", "retail-documents", "import-exports",
                "scheduled_jobs", "job_execution_records", "shedlock")) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class), table);
        }
    }

    @Test
    void legacyCatalogIsNotSilentlyConsolidatedIntoTheApplication() {
        Flyway.configure().locations("classpath:db/legacy-reference/order-service").dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES(201,'LEGACY-201','WEB','DRAFT',123.45,'CNY')");
        var beforeTables = tables();
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate("commerce", dataSource));
        assertTrue(failure.getMessage().contains("explicit cross-database adoption mapping"));
        assertEquals(beforeTables, tables());
        assertEquals(before, snapshot());
    }

    @Test
    void anUnimplementedRequiredModuleStillRejectsBeforeOpeningAConnection() throws Exception {
        composer.migrate("commerce", dataSource);
        var before = snapshot();
        var noConnections = new AbstractDataSource() {
            @Override public Connection getConnection() { throw new AssertionError("Incomplete production map opened a connection"); }
            @Override public Connection getConnection(String user, String password) { return getConnection(); }
        };
        String source;
        try (var stream = new ClassPathResource(ApplicationMigrationManifest.SOURCE).getInputStream()) {
            source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (var appModule : Map.of("commerce", "inventory-service", "payment", "pay-wechat-adapter",
                "integration", "oms-sap-adapter", "management", "configuration-service").entrySet()) {
            String application = appModule.getKey();
            var unsupported = new ApplicationMigrationManifest(new ByteArrayResource(source
                    .replace(appModule.getValue(), "unimplemented-" + application).getBytes(StandardCharsets.UTF_8)));
            var failure = assertThrows(IllegalStateException.class,
                    () -> new ApplicationMigrationComposer(unsupported).migrate(application, noConnections));
            assertTrue(failure.getMessage().contains("missing modules="));
        }
        assertEquals(before, snapshot());
    }

    @Test
    void productionCommerceDoesNotSilentlyAdoptCompositionTestScope() {
        composer.migrate("commerce", dataSource);
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class,
                () -> new ApplicationMigrationComposer().migrate("commerce", dataSource));
        assertTrue(failure.getMessage().contains("owner/scope mismatch"));
        assertEquals(before, snapshot());
    }

    @Test
    void finalDomainsPreserveTheCompleteSixteenMigrationPrefix() {
        Flyway.configure().locations("classpath:" + fixture.resourceDirectory("commerce"))
                .table("ce_schema_history").target("16").placeholders(composer.placeholders("commerce"))
                .dataSource(dataSource).load().migrate();
        jdbc.update("INSERT INTO `retail-documents`(id,document_no,document_type,order_no,customer_id,total_amount,currency,print_count,status)"
                + " VALUES(101,'EXISTING-DOCUMENT','FIXTURE','EXTERNAL-ORDER-REF','EXTERNAL-CUSTOMER-REF',1234.56,'CNY',0,'DRAFT')");
        jdbc.update("INSERT INTO scheduled_jobs(id,job_name,job_type,status,next_run_at)"
                + " VALUES(102,'existing fixture','FIXTURE','PENDING','2027-01-02 03:04:05.123456')");
        jdbc.update("INSERT INTO shedlock(name,lock_until,locked_at,locked_by)"
                + " VALUES('fixture-preserved','2027-01-02 03:14:05.123','2027-01-02 03:04:05.123','fixture-worker')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        composer.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=16 ORDER BY installed_rank"));
        assertEquals(36, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        var addedTables = new java.util.HashSet<>(fixture.tablesAtVersion("commerce", 23));
        addedTables.removeAll(fixture.tablesAtVersion("commerce", 16));
        assertEquals(20, addedTables.size());
        for (String table : addedTables) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM `" + table + "`", Integer.class), table);
        }
    }

    @Test
    void ownershipMigrationPreservesOrdersWithoutAssigningLegacyOwnership() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("21").load().migrate();
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) "
                + "VALUES(980,'EXISTING-980','WEB','CONFIRMED',42.15,'CNY')");
        jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,line_total,currency,stock_hold_id) "
                + "VALUES(981,980,1,'EXISTING-SKU',1,42.15,'CNY','EXTERNAL-HOLD')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        production.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=21 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership", Integer.class));
        assertEquals(36, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        var upgraded = snapshot();
        production.migrate("commerce", dataSource);
        assertEquals(upgraded, snapshot());
    }

    @Test
    void cartAndLineOwnershipMigrationPreservesExistingCheckoutAndStockHoldData() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("22").load().migrate();
        jdbc.update("INSERT INTO carts(id,cart_no,total_amount) VALUES(979,'EXISTING-CART','41.90')");
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) "
                + "VALUES(980,'OWNED-ORDER','WEB','CONFIRMED',41.90,'CNY')");
        jdbc.update("INSERT INTO order_ownership VALUES(980,'tenant','maison','market','seller',0)");
        jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,line_total,currency,stock_hold_id) "
                + "VALUES(981,980,1,'EXISTING-SKU',1,41.90,'CNY','LEGACY-HOLD')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        before.get("order_ownership").forEach(row -> {
            row.put("guest_owner_key", null);
            row.put("order_no", "OWNED-ORDER");
        });

        production.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=22 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM cart_ownership", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_line_stock_snapshot", Integer.class));
        assertEquals(36, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void guestOwnershipUpgradeKeepsPriorTransactionsUnclaimed() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("24").load().migrate();
        jdbc.update("INSERT INTO carts(id,cart_no,guest) VALUES(979,'LEGACY-GUEST-CART',TRUE)");
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency,guest) "
                + "VALUES(980,'LEGACY-GUEST-ORDER','WEB','DRAFT',41.90,'CNY',TRUE)");
        jdbc.update("INSERT INTO cart_ownership VALUES(979,'tenant','maison','market','seller',0)");
        jdbc.update("INSERT INTO order_ownership VALUES(980,'tenant','maison','market','seller',0)");
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        before.get("cart_ownership").forEach(row -> row.put("guest_owner_key", null));
        before.get("order_ownership").forEach(row -> row.put("guest_owner_key", null));

        var guestUpgrade = Flyway.configure().configuration(prepared.getConfiguration()).target("25").load();
        guestUpgrade.migrate();
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=24 ORDER BY installed_rank"));
        assertEquals("V25__guest_transaction_ownership.sql",
                jdbc.queryForObject("SELECT script FROM ce_schema_history WHERE version='25'", String.class));
        var upgraded = snapshot();
        guestUpgrade.migrate();
        assertEquals(upgraded, snapshot());
    }

    @Test
    void numberUpgradePreservesExistingOwnershipAndNeverAssignsUnresolvedRecords() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("25").load().migrate();
        jdbc.update("INSERT INTO carts(id,cart_no) VALUES(979,'OWNED-CART'),(980,'UNRESOLVED-CART')");
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) "
                + "VALUES(981,'OWNED-ORDER','WEB','DRAFT',41.90,'CNY'),(982,'UNRESOLVED-ORDER','WEB','DRAFT',7.00,'CNY')");
        jdbc.update("INSERT INTO cart_ownership(cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,version,guest_owner_key) "
                + "VALUES(979,'tenant','maison','market','seller',0,UNHEX(REPEAT('A5',32)))");
        jdbc.update("INSERT INTO order_ownership(order_id,tenant_id,maison_id,market_id,selling_legal_entity_id,version,guest_owner_key) "
                + "VALUES(981,'tenant','maison','market','seller',0,UNHEX(REPEAT('B6',32)))");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update("INSERT INTO carts(cart_no) VALUES('OWNED-CART')"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update("INSERT INTO orders(order_no,channel,status,total_amount,currency) VALUES('OWNED-ORDER','WEB','DRAFT',1,'CNY')"));
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        var orders = jdbc.queryForList("SELECT * FROM orders ORDER BY id");
        var carts = jdbc.queryForList("SELECT * FROM carts ORDER BY id");

        production.migrate("commerce", dataSource);
        assertEquals(orders, jdbc.queryForList("SELECT * FROM orders ORDER BY id"));
        assertEquals(carts, jdbc.queryForList("SELECT * FROM carts ORDER BY id"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=25 ORDER BY installed_rank"));
        assertEquals("OWNED-ORDER", jdbc.queryForObject("SELECT order_no FROM order_ownership WHERE order_id=981", String.class));
        assertEquals("OWNED-CART", jdbc.queryForObject("SELECT cart_no FROM cart_ownership WHERE cart_id=979", String.class));
        assertEquals("B6".repeat(32), jdbc.queryForObject("SELECT HEX(guest_owner_key) FROM order_ownership WHERE order_id=981", String.class));
        assertEquals("A5".repeat(32), jdbc.queryForObject("SELECT HEX(guest_owner_key) FROM cart_ownership WHERE cart_id=979", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership WHERE order_id=982", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM cart_ownership WHERE cart_id=980", Integer.class));
        var invalidLink = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE order_ownership SET order_no='UNRESOLVED-ORDER' WHERE order_id=981"));
        assertTrue(invalidLink.getMessage().contains("fk_order_ownership_order_number"));
    }

    @Test
    void sagaOwnershipUpgradePreservesHistoryWithoutAdoptingExistingInstances() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("26").load().migrate();
        jdbc.update("INSERT INTO saga_instances(id,saga_key,saga_type,status,payload) VALUES (?,?,?,?,?)",
                991, "historical-saga", "TEST", "PENDING", "{\"tenant\":\"guessed\"}");
        jdbc.update("INSERT INTO saga_steps(id,saga_instance_id,step_index,step_name) VALUES (992,991,0,'historical-step')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        production.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=26 ORDER BY installed_rank"));
        assertEquals("V27__saga_instance_ownership.sql",
                jdbc.queryForObject("SELECT script FROM ce_schema_history WHERE version='27'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM saga_instance_ownership", Integer.class));
        var invalidLink = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO saga_instance_ownership VALUES (999,'tenant','maison','market','seller',0)"));
        assertTrue(invalidLink.getMessage().contains("fk_saga_instance_ownership"));
    }

    @Test
    void orderSagaUpgradePreservesV31AndRequiresBothOriginalOwners() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("31").load().migrate();
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES (2001,'SAGA-LINK','WEB','DRAFT',12.00,'CNY')");
        jdbc.update("""
                INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2001,'SAGA-LINK','tenant-a','a','cn','seller',0)
                """);
        jdbc.update("INSERT INTO saga_instances(id,saga_key,saga_type,status) VALUES (3001,'legacy','TEST','PENDING'),(3002,'owned','TEST','PENDING')");
        jdbc.update("INSERT INTO saga_instance_ownership VALUES (3002,'tenant-a','a','cn','seller',0)");
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        before.forEach((table, rows) -> assertEquals(rows, jdbc.queryForList("SELECT * FROM `" + table + "`"), table));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=31 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_saga_link", Integer.class));
        assertEquals(List.of("saga_instance_id", "step_index", "id"), jdbc.queryForList("""
                SELECT column_name FROM information_schema.statistics
                WHERE table_schema=DATABASE() AND table_name='saga_steps' AND index_name='idx_saga_step_trace'
                ORDER BY seq_in_index
                """, String.class));
        String insert = "INSERT INTO order_saga_link VALUES (?,?,'tenant-a',?,'cn','seller')";
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 3001, 2001, "a")).getMessage().contains("fk_order_saga_instance_scope"));
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 3002, 9999, "a")).getMessage().contains("fk_order_saga_order_scope"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(insert, 3002, 2001, "A"));
        assertEquals(1, jdbc.update(insert, 3002, 2001, "a"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(insert, 3002, 2001, "a"));
    }

    @Test
    void logisticsUpgradePreservesV32AndCannotGuessHistoricalTracking() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("32").load().migrate();
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES (2001,'OLD-SHIP','WEB','SHIPPED',12.00,'CNY')");
        jdbc.update("""
                INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2001,'OLD-SHIP','tenant-a','a','cn','seller',0)
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        before.forEach((table, rows) -> assertEquals(rows, jdbc.queryForList("SELECT * FROM `" + table + "`"), table));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=32 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_logistics_observation", Integer.class));
        String insert = """
                INSERT INTO order_logistics_observation (order_id,tenant_id,maison_id,market_id,selling_legal_entity_id,
                    source_key,event_id,shipment_id,event_kind,occurred_at)
                VALUES (2001,?,'a','cn','seller',UNHEX(REPEAT('11',32)),'018f3b2e-7c8d-7e8f-9a0b-1c2d3e4f5a6b',
                    'fixture-tracking',?,'2026-12-09 23:00:00')
                """;
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, "tenant-b", "SHIPPED")).getMessage().contains("fk_order_logistics_owner"));
        var wrongKind = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> jdbc.update(insert, "tenant-a", "UNKNOWN"));
        assertEquals(3819, wrongKind.getSQLException().getErrorCode());
        assertTrue(wrongKind.getSQLException().getMessage().contains("chk_order_logistics_kind"));
        assertEquals(1, jdbc.update(insert, "tenant-a", "SHIPPED"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(insert, "tenant-a", "SHIPPED"));
    }

    @Test
    void checkoutLineageUpgradePreservesLegacyCartsAndRequiresBothScopedParents() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("33").load().migrate();
        jdbc.update("""
                INSERT INTO carts (id,cart_no,master_cart_id) VALUES
                   (2110,'ORIGINAL-CART',NULL),(2111,'LEGACY-CHECKOUT','ORIGINAL-CART'),(2112,'OTHER-TENANT-CART',NULL)
                """);
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2110,'ORIGINAL-CART','tenant-a','a','cn','seller',0),
                       (2111,'LEGACY-CHECKOUT','tenant-a','a','cn','seller',0),
                       (2112,'OTHER-TENANT-CART','tenant-b','a','cn','seller',0)
                """);
        jdbc.update("""
                INSERT INTO cart_items (id,cart_id,line_id,master_cart_line_id,qty)
                VALUES (2120,2110,'old-master-line',NULL,4),(2121,2111,'old-checkout-line','old-master-line',2),
                       (2122,2112,'other-tenant-line',NULL,2)
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        before.forEach((table, rows) -> assertEquals(rows, jdbc.queryForList("SELECT * FROM `" + table + "`"), table));
        assertEquals(history, jdbc.queryForList(
                "SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=33 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM checkout_cart_lineage", Integer.class));
        String insert = """
                INSERT INTO checkout_cart_lineage (checkout_line_id,checkout_cart_id,master_line_id,master_cart_id,
                                                   tenant_id,maison_id,market_id,selling_legal_entity_id,quantity)
                VALUES (?,?,?,?,?,'a','cn','seller',?)
                """;
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2121, 2111, 2122, 2112, "tenant-a", 2))
                .getMessage().contains("fk_checkout_lineage_master_owner"));
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2122, 2112, 2120, 2110, "tenant-a", 2))
                .getMessage().contains("fk_checkout_lineage_checkout_owner"));
        assertTrue(assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2122, 2111, 2120, 2110, "tenant-a", 2))
                .getMessage().contains("fk_checkout_lineage_checkout_line"));
        var badQuantity = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> jdbc.update(insert, 2121, 2111, 2120, 2110, "tenant-a", 0));
        assertEquals(3819, badQuantity.getSQLException().getErrorCode());
        assertEquals(1, jdbc.update(insert, 2121, 2111, 2120, 2110, "tenant-a", 2));
    }

    @Test
    void quoteUpgradeKeepsV34CartsWithoutInferringPriceAuthority() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("34").load().migrate();
        jdbc.update("INSERT INTO carts (id,cart_no,total_amount,currency) VALUES (2200,'ORIGINAL-QUOTED-CART','19.99','CNY')");
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2200,'ORIGINAL-QUOTED-CART','tenant-a','a','cn','seller',0)
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        before.forEach((table, rows) -> assertEquals(rows, jdbc.queryForList("SELECT * FROM `" + table + "`"), table));
        assertEquals(history, jdbc.queryForList(
                "SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=34 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM checkout_quote_snapshot", Integer.class));
        String insert = """
                INSERT INTO checkout_quote_snapshot (quote_id,cart_id,tenant_id,maison_id,market_id,
                    selling_legal_entity_id,cart_version,currency,price_source,price_version,rounding_mode,
                    created_at,expires_at,total_amount,breakdown)
                VALUES ('cb951d25-200a-45ba-9d11-445ed4e23c31',2200,?,'a','cn','seller',0,'CNY',
                    'test-provider','v1','HALF_UP','2026-12-09 20:00:00',?,19.99,JSON_OBJECT())
                """;
        var wrongOwner = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, "tenant-b", "2026-12-09 21:00:00"));
        assertTrue(wrongOwner.getMessage().contains("fk_checkout_quote_owner"));
        var wrongTime = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> jdbc.update(insert, "tenant-a", "2026-12-09 20:00:00"));
        assertEquals(3819, wrongTime.getSQLException().getErrorCode());
        assertTrue(wrongTime.getMessage().contains("chk_checkout_quote_facts"));
        assertEquals(1, jdbc.update(insert, "tenant-a", "2026-12-09 21:00:00"));
    }

    @Test
    void orderQuoteUpgradeRetainsV35AndRequiresMatchingOrderQuoteCartAndScope() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("35").load().migrate();
        jdbc.update("""
                INSERT INTO carts (id,cart_no) VALUES (2300,'QUOTE-CART'),(2301,'OTHER-CART')
                """);
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2300,'QUOTE-CART','tenant-a','a','cn','seller',0),(2301,'OTHER-CART','tenant-a','a','cn','seller',0)
                """);
        jdbc.update("""
                INSERT INTO orders (id,order_no,channel,status,total_amount,currency)
                VALUES (2310,'OWNED-ORDER','WEB','DRAFT',19.99,'CNY'),(2311,'FOREIGN-ORDER','WEB','DRAFT',19.99,'CNY'),
                       (2312,'SECOND-OWNED','WEB','DRAFT',19.99,'CNY')
                """);
        jdbc.update("""
                INSERT INTO order_ownership (order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (2310,'OWNED-ORDER','tenant-a','a','cn','seller',0),
                       (2311,'FOREIGN-ORDER','tenant-b','a','cn','seller',0),
                       (2312,'SECOND-OWNED','tenant-a','a','cn','seller',0)
                """);
        jdbc.update("""
                INSERT INTO checkout_quote_snapshot (quote_id,cart_id,tenant_id,maison_id,market_id,
                    selling_legal_entity_id,cart_version,currency,price_source,price_version,rounding_mode,
                    created_at,expires_at,total_amount,breakdown)
                VALUES ('957738ab-da98-4bad-a837-9ec6ab089102',2300,'tenant-a','a','cn','seller',0,'CNY',
                    'test-provider','v1','HALF_UP','2026-12-09 20:00:00','2026-12-09 21:00:00',19.99,JSON_OBJECT())
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        before.forEach((table, rows) -> assertEquals(rows, jdbc.queryForList("SELECT * FROM `" + table + "`"), table));
        assertEquals(history, jdbc.queryForList(
                "SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=35 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_checkout_quote", Integer.class));
        String insert = """
                INSERT INTO order_checkout_quote (order_id,cart_id,quote_id,tenant_id,maison_id,market_id,selling_legal_entity_id)
                VALUES (?,?,'957738ab-da98-4bad-a837-9ec6ab089102',?,'a','cn','seller')
                """;
        var wrongOrder = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2311, 2300, "tenant-a"));
        assertTrue(wrongOrder.getMessage().contains("fk_order_checkout_order"));
        var wrongQuote = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2311, 2300, "tenant-b"));
        assertTrue(wrongQuote.getMessage().contains("fk_order_checkout_quote"));
        var wrongCart = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(insert, 2310, 2301, "tenant-a"));
        assertTrue(wrongCart.getMessage().contains("fk_order_checkout_quote"));
        assertEquals(1, jdbc.update(insert, 2310, 2300, "tenant-a"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update(insert, 2312, 2300, "tenant-a"));
    }

    @Test
    void orderExportUpgradeDoesNotAuthorizeLegacyJobsOrFileUrls() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("27").load().migrate();
        jdbc.update("""
                INSERT INTO `import-exports`(id,job_no,job_name,job_type,entity_type,status,tenant_id,
                    file_format,success_records,failed_records,file_url)
                VALUES(993,'historical-export','Legacy job','EXPORT','orders','COMPLETED','unverified-tenant',
                    'csv',12,0,'file-reference-from-history')
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        production.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=27 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_csv_export_scope", Integer.class));
        assertEquals(List.of("tenant_id", "maison_id", "market_id", "selling_legal_entity_id", "job_id"),
                jdbc.queryForList("""
                        SELECT column_name FROM information_schema.statistics
                        WHERE table_schema=DATABASE() AND table_name='order_csv_export_scope'
                          AND index_name='idx_order_csv_scope_job'
                        ORDER BY seq_in_index
                        """, String.class));
        var invalidLink = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO order_csv_export_scope(job_id,tenant_id,maison_id,market_id,selling_legal_entity_id,filters)
                        VALUES(999,'tenant','maison','market','seller','{}')
                        """));
        assertTrue(invalidLink.getMessage().contains("fk_order_csv_export_job"));
    }

    @Test
    void localCommandReceiptUpgradePreservesLegacyRecordsWithoutInferredScope() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("28").load().migrate();
        jdbc.update("""
                INSERT INTO idempotency_records(idempotency_key, response_payload, in_flight, expires_at)
                VALUES ('legacy-unscoped', '{"receipt":"fixture"}', FALSE, '2030-01-01 00:00:00')
                """);
        var before = snapshot();
        var history = before.remove("ce_schema_history");
        production.migrate("commerce", dataSource);
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=28 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class));
    }

    @Test
    void orderAcceptanceReceiptUpgradePreservesCompletedExportReceipts() {
        var production = new ApplicationMigrationComposer();
        var prepared = production.prepare("commerce", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("30").load().migrate();
        jdbc.update("""
                INSERT INTO scoped_command_receipt
                    (tenant_id, actor_digest, command_name, request_key, request_digest, claim_id, result_id)
                VALUES ('fixture', UNHEX(REPEAT('A0',32)), 'ORDER_EXPORT_SUBMIT', UNHEX(REPEAT('B0',16)),
                        UNHEX(REPEAT('C0',32)), UNHEX(REPEAT('D0',16)), 17)
                """);
        String oldColumns = """
                SELECT tenant_id, HEX(actor_digest), command_name, HEX(request_key), HEX(request_digest),
                    HEX(claim_id), result_id, created_at FROM scoped_command_receipt
                """;
        var export = jdbc.queryForMap(oldColumns);
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        production.migrate("commerce", dataSource);
        assertEquals(export, jdbc.queryForMap(oldColumns));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=30 ORDER BY installed_rank"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM scoped_command_receipt WHERE order_version IS NULL AND projection_event_id IS NULL
                """, Integer.class));
        var wrongShape = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> jdbc.update("UPDATE scoped_command_receipt SET command_name='ORDER_ACCEPT'"));
        assertEquals(3819, wrongShape.getSQLException().getErrorCode());
        assertTrue(wrongShape.getMessage().contains("ck_scoped_receipt_order_result"));
    }

    @Test
    void emptyApplicationHistoryCannotResumeWithoutARecordedMigration() {
        composer.migrate("commerce", dataSource);
        jdbc.update("DELETE FROM ce_schema_history");
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate("commerce", dataSource));
        assertTrue(failure.getMessage().contains("empty application history"));
        assertEquals(before, snapshot());
    }

    @Test
    void failedApplicationHistoryIsNotRepaired() {
        composer.migrate("commerce", dataSource);
        jdbc.update("UPDATE ce_schema_history SET success=0 WHERE version='3'");
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate("commerce", dataSource));
        assertTrue(failure.getMessage().contains("failed application history"));
        assertEquals(before, snapshot());
    }

    @Test
    void unknownChecksumAndOwnerScopeCannotAdvanceTheApplicationChain() {
        composer.migrate("commerce", dataSource);
        jdbc.update("UPDATE ce_schema_history SET checksum=1234 WHERE version='3'");
        var before = snapshot();
        assertThrows(RuntimeException.class, () -> composer.migrate("commerce", dataSource));
        assertEquals(before, snapshot());
        jdbc.update("UPDATE ce_schema_owner SET scope='application'");
        before = snapshot();
        var failure = assertThrows(IllegalStateException.class, () -> composer.migrate("commerce", dataSource));
        assertTrue(failure.getMessage().contains("owner/scope mismatch"));
        assertEquals(before, snapshot());
    }

    private List<String> tables() { return jdbc.queryForList("SHOW TABLES", String.class).stream().sorted().toList(); }

    private Map<String, List<Map<String, Object>>> snapshot() {
        var result = new java.util.TreeMap<String, List<Map<String, Object>>>();
        for (String table : tables()) result.put(table, jdbc.queryForList("SELECT * FROM `" + table.replace("`", "``") + "`"));
        return result;
    }
}
