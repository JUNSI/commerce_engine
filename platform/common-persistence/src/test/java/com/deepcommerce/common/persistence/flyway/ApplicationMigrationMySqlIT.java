package com.deepcommerce.common.persistence.flyway;

import com.mysql.cj.jdbc.MysqlDataSource;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit integration run against a disposable loopback MySQL instance only. */
class ApplicationMigrationMySqlIT {
    private final ApplicationMigrationComposer composer = new ApplicationMigrationComposer();

    private MysqlDataSource freshDatabase() throws SQLException {
        int port = Integer.parseInt(System.getenv("CE_TEST_MYSQL_PORT"));
        String schema = "ce_it_" + UUID.randomUUID().toString().replace("-", "");
        MysqlDataSource db = new MysqlDataSource();
        db.setServerName("127.0.0.1");
        db.setPort(port);
        db.setUser(System.getenv("CE_TEST_MYSQL_USER"));
        db.setPassword(System.getenv("CE_TEST_MYSQL_PASSWORD"));
        try (var connection = db.getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + schema);
        }
        db.setDatabaseName(schema);
        return db;
    }

    @Test
    void standaloneAdminPreservesDeployedOrderPrecisionAndHistory() throws Exception {
        var db = freshDatabase();
        var location = "filesystem:../../services/admin-bff-service/src/main/resources/db/migration";
        Flyway.configure().dataSource(db).locations(location).target("6").load().migrate();
        var jdbc = new JdbcTemplate(db);
        var deployed = java.nio.file.Files.readString(java.nio.file.Path.of(
                "../../deploy/db-migrations/admin-bff-service/V2__admin_bff_entities.sql"));
        int start = deployed.indexOf("CREATE TABLE IF NOT EXISTS orders (");
        // Both deploy templates omit the precision required by MySQL for DATETIME(3).
        jdbc.execute(deployed.substring(start, deployed.indexOf(';', start))
                .replace("CURRENT_TIMESTAMP", "CURRENT_TIMESTAMP(3)"));
        jdbc.update("INSERT INTO orders(order_no,status,total_amount,currency,risk_reason) "
                + "VALUES ('A-1','PAID',123.4567,'EUR',REPEAT('x',400))");
        var upgrade = Flyway.configure().dataSource(db).locations(location).load();
        assertEquals(4, upgrade.migrate().migrationsExecuted);
        assertEquals(0, upgrade.migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE order_no='A-1' "
                + "AND status='PAID' AND total_amount=123.4567 AND currency='EUR' AND LENGTH(risk_reason)=400 "
                + "AND version=0 AND ecom_decision IS NULL AND ecom_comment IS NULL AND payment_method IS NULL",
                Integer.class));
    }

    @Test
    void standaloneAdminUpgradesLegacyEventsWithoutInventingIdentity() throws SQLException {
        var db = freshDatabase();
        var location = "filesystem:../../services/admin-bff-service/src/main/resources/db/migration";
        var previous = Flyway.configure().dataSource(db).locations(location).target("8").load();
        assertEquals(8, previous.migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name) VALUES ('old','created','audit')");
        jdbc.update("INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload,aggregate_version) "
                + "VALUES ('order','A','created','legacy',9)");

        var upgrade = Flyway.configure().dataSource(db).locations(location).load();
        assertEquals(2, upgrade.migrate().migrationsExecuted);
        var restart = Flyway.configure().dataSource(db).locations(location).load();
        restart.validate();
        assertEquals(0, restart.migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM consumed_events
                WHERE event_id='old' AND event_type='created' AND handler_name='audit'
                  AND tenant_id IS NULL AND event_fingerprint IS NULL AND aggregate_source IS NULL
                  AND aggregate_id IS NULL AND aggregate_version IS NULL AND processing_token IS NULL AND outcome IS NULL
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events
                WHERE aggregate_type='order' AND aggregate_id='A' AND aggregate_version=9 AND payload='legacy'
                  AND event_type='created' AND event_version='1.0' AND processed_at IS NULL
                  AND event_id IS NULL AND tenant_id IS NULL AND source_service IS NULL AND trace_id IS NULL
                  AND release_id IS NULL AND correlation_id IS NULL AND channel IS NULL AND store_code IS NULL
                  AND biz_key IS NULL AND lease_token IS NULL AND lease_until IS NULL
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
        String insert = "INSERT INTO inbox_aggregate_versions(tenant_id,consumer_name,aggregate_source,aggregate_id) "
                + "VALUES (?, 'audit', 'order', 'A')";
        assertEquals(1, jdbc.update(insert, "Tenant"));
        assertEquals(1, jdbc.update(insert, "tenant"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> jdbc.update(insert, "Tenant"));
    }

    @Test
    void standaloneAdminCreatesOrderProjectionOnEmptyDatabase() throws SQLException {
        var db = freshDatabase();
        var migrations = Flyway.configure().dataSource(db)
                .locations("filesystem:../../services/admin-bff-service/src/main/resources/db/migration").load();
        assertEquals(10, migrations.migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO orders(order_no,status,customer_id,total_amount,risk_decision,risk_reason,"
                + "ecom_decision,ecom_comment,cancel_reason,payment_method) "
                + "VALUES ('A','PAID',42,10.01,'ok','r','ok','c',NULL,'card')");
        assertEquals(0, migrations.migrate().migrationsExecuted);
        assertEquals("card", jdbc.queryForObject("SELECT payment_method FROM orders WHERE order_no='A'", String.class));
    }

    @Test
    void standaloneAdminPreservesUnknownAuditOutcomeAndFullSnapshots() throws SQLException {
        var db = freshDatabase();
        var location = "filesystem:../../services/admin-bff-service/src/main/resources/db/migration";
        var previous = Flyway.configure().dataSource(db).locations(location).target("9").load();
        assertEquals(9, previous.migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        jdbc.update("""
                INSERT INTO admin_audit_logs(entity_type,entity_id,action,before_snapshot,after_snapshot,created_at)
                VALUES ('ORDER','old','update',REPEAT('b',5000),REPEAT('a',5000),'2026-01-02 03:04:05.123')
                """);
        var upgrade = Flyway.configure().dataSource(db).locations(location).load();
        assertEquals(1, upgrade.migrate().migrationsExecuted);
        String trace = "t".repeat(64);
        jdbc.update("""
                INSERT INTO admin_audit_logs(entity_type,entity_id,action,trace_id,result)
                VALUES ('ORDER','new','update',?,'FAIL')
                """, trace);
        var restart = Flyway.configure().dataSource(db).locations(location).load();
        restart.validate();
        assertEquals(0, restart.migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM admin_audit_logs
                WHERE entity_id='old' AND trace_id IS NULL AND result IS NULL
                  AND before_snapshot=REPEAT('b',5000) AND after_snapshot=REPEAT('a',5000)
                  AND created_at='2026-01-02 03:04:05.123'
                """, Integer.class));
        assertEquals(trace, jdbc.queryForObject(
                "SELECT trace_id FROM admin_audit_logs WHERE entity_id='new' AND result='FAIL'", String.class));
    }

    private Flyway domainMigrations(MysqlDataSource db) {
        return Flyway.configure().dataSource(db).locations("classpath:db/migration",
                "filesystem:../../services/admin-domain-service/src/main/resources/db/migration").load();
    }

    @Test
    void standaloneDomainUpgradesSharedV2WithoutClaimingHistory() throws SQLException {
        var db = freshDatabase();
        var legacy = Flyway.configure().dataSource(db).locations("classpath:db/migration").load();
        assertEquals(1, legacy.migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload) "
                + "VALUES ('legacy','X','changed','original')");
        var upgrade = domainMigrations(db);
        StandaloneAdminMigrations.migrateDomain(upgrade);
        var restart = domainMigrations(db);
        StandaloneAdminMigrations.migrateDomain(restart);
        restart.validate();
        assertEquals(0, restart.migrate().migrationsExecuted);
        assertEquals(4, restart.info().applied().length);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events WHERE payload='original' AND tenant_id IS NULL
                  AND event_id IS NULL AND event_version IS NULL AND aggregate_version IS NULL
                  AND processed_at IS NULL AND source_service IS NULL
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM approvals", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM approval_history", Integer.class));
    }

    @Test
    void standaloneAdminRejectsUntrackedTablesBeforeAnyDdl() throws SQLException {
        var db = freshDatabase();
        var jdbc = new JdbcTemplate(db);
        var location = "filesystem:../../services/admin-bff-service/src/main/resources/db/migration";
        Flyway.configure().dataSource(db).locations(location).target("9").load().migrate();
        jdbc.execute("CREATE TABLE work_items(id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO work_items VALUES (42)");
        var bff = Flyway.configure().dataSource(db).locations(location).load();
        assertThrows(IllegalStateException.class, () -> StandaloneAdminMigrations.migrateBff(bff));
        assertThrows(IllegalStateException.class, () -> StandaloneAdminMigrations.migrateDomain(domainMigrations(db)));
        assertEquals(9, bff.info().applied().length);
        assertEquals(42L, jdbc.queryForObject("SELECT id FROM work_items", Long.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema=DATABASE() AND table_name='adapter_config_history'
                """, Integer.class));

        var shared = freshDatabase();
        var other = new JdbcTemplate(shared);
        Flyway.configure().dataSource(shared).locations("classpath:db/migration").load().migrate();
        other.execute("CREATE TABLE approvals(id BIGINT PRIMARY KEY)");
        other.update("INSERT INTO approvals VALUES (17)");
        assertThrows(IllegalStateException.class, () -> StandaloneAdminMigrations.migrateDomain(domainMigrations(shared)));
        assertEquals(17L, other.queryForObject("SELECT id FROM approvals", Long.class));
        assertEquals(1, domainMigrations(shared).info().applied().length);
        assertEquals(0, other.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema=DATABASE() AND table_name='idempotency_records'
                """, Integer.class));
    }

    @Test
    void standaloneAdminHistoryCanBeReadWithoutWriteOrCrossDatabaseGrants() throws SQLException {
        var bff = freshDatabase();
        var domain = freshDatabase();
        StandaloneAdminMigrations.migrateBff(Flyway.configure().dataSource(bff)
                .locations("filesystem:../../services/admin-bff-service/src/main/resources/db/migration").load());
        StandaloneAdminMigrations.migrateDomain(domainMigrations(domain));
        for (var db : java.util.List.of(bff, domain)) {
            var other = db == bff ? domain : bff;
            var jdbc = new JdbcTemplate(db);
            jdbc.update("""
                    INSERT INTO reconciliation_records(reconciliation_no,platform_amount,channel_amount,diff_amount)
                    VALUES ('old',123.4567,123.4500,0.0067)
                    """);
            String reader = "audit_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
            String password = UUID.randomUUID().toString();
            String account = "'" + reader + "'@'%'";
            jdbc.execute("CREATE USER " + account + " IDENTIFIED BY '" + password + "'");
            try {
                jdbc.execute("GRANT SELECT ON `" + db.getDatabaseName() + "`.reconciliation_records TO " + account);
                var restricted = new MysqlDataSource();
                restricted.setServerName("127.0.0.1");
                restricted.setPort(db.getPort());
                restricted.setDatabaseName(db.getDatabaseName());
                restricted.setUser(reader);
                restricted.setPassword(password);
                try (var connection = restricted.getConnection(); var statement = connection.createStatement()) {
                    try (var rows = statement.executeQuery("SELECT diff_amount FROM reconciliation_records")) {
                        assertTrue(rows.next());
                        assertEquals(new java.math.BigDecimal("0.0067"), rows.getBigDecimal(1));
                        assertFalse(rows.next());
                    }
                    for (String sql : java.util.List.of(
                            "UPDATE reconciliation_records SET diff_amount=0",
                            "DELETE FROM reconciliation_records",
                            "INSERT INTO approvals(approval_no) VALUES ('forbidden')",
                            "SELECT * FROM admin_audit_logs",
                            "SELECT * FROM `" + other.getDatabaseName() + "`.reconciliation_records")) {
                        assertEquals(1142, assertThrows(SQLException.class, () -> statement.execute(sql)).getErrorCode());
                    }
                }
            } finally {
                jdbc.execute("DROP USER " + account);
            }
        }
    }

    @Test
    void standaloneSagaPreservesDeployedDefinitionsAndCreatesMissingRegistry() throws Exception {
        for (boolean deployed : new boolean[]{true, false}) {
            var db = freshDatabase();
            var location = "filesystem:../../services/saga-orchestrator-service/src/main/resources/db/migration";
            Flyway.configure().dataSource(db).locations(location).target("5").load().migrate();
            var jdbc = new JdbcTemplate(db);
            String insert = "INSERT INTO saga_definitions(saga_type,saga_name,yaml_content,version,created_by,updated_by)"
                    + " VALUES ('S1','test','steps: []',7,'a','b')";
            if (deployed) {
                String legacy = java.nio.file.Files.readString(java.nio.file.Path.of(
                        "../../deploy/db-migrations/saga-orchestrator-service/V3__saga_definitions.sql"));
                jdbc.execute(legacy.substring(legacy.indexOf("CREATE TABLE"))
                        .replace("CURRENT_TIMESTAMP", "CURRENT_TIMESTAMP(3)"));
                jdbc.update(insert);
            }
            var registry = Flyway.configure().dataSource(db).locations(location).target("6").load();
            assertEquals(1, registry.migrate().migrationsExecuted);
            assertEquals(0, registry.migrate().migrationsExecuted);
            var upgrade = Flyway.configure().dataSource(db).locations(location).load();
            assertEquals(4, upgrade.migrate().migrationsExecuted);
            assertEquals("10", upgrade.info().current().getVersion().getVersion());
            if (!deployed) {
                jdbc.update(insert);
            }
            assertEquals(0, upgrade.migrate().migrationsExecuted);
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM saga_definitions WHERE saga_type='S1' "
                    + "AND version=7 AND yaml_content='steps: []' AND created_by='a' AND updated_by='b'", Integer.class));
        }
    }

    @ParameterizedTest(name = "{0} after V{1} must not adopt {2}")
    @CsvSource({
            "commerce, 1, order_ownership",
            "commerce, 1, order_line_stock_snapshot",
            "commerce, 1, cart_ownership",
            "commerce, 1, saga_instance_ownership",
            "payment, 1, payment_ownership",
            "payment, 1, refund_ownership",
            "management, 1, config_entries",
            "management, 2, role_permissions",
            "management, 4, config_entry_ownership",
            "management, 5, inbox_aggregate_versions",
            "integration, 1, message_audits",
            "integration, 2, reconciliation_discrepancies",
            "integration, 4, inbox_aggregate_versions"
    })
    void rejectsUntrackedTablesBeforeAnyPendingDdl(String owner, String target, String table) throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db)
                .locations("classpath:" + new ApplicationMigrationManifest().directory(owner))
                .placeholders(java.util.Map.of("ce_application_owner", owner, "ce_schema_scope", "application"))
                .target(target).load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE " + table + " (id BIGINT PRIMARY KEY, marker VARCHAR(32) NOT NULL)");
        jdbc.update("INSERT INTO " + table + " VALUES (42, 'existing')");
        String history = "SELECT * FROM flyway_schema_history ORDER BY installed_rank";
        var beforeHistory = jdbc.queryForList(history);
        var beforeTables = tableDefinitions(jdbc);

        var failure = assertThrows(IllegalStateException.class, () -> composer.prepare(owner, db));

        assertTrue(failure.getMessage().contains(table), failure::getMessage);
        assertEquals(beforeHistory, jdbc.queryForList(history));
        assertEquals(beforeTables, tableDefinitions(jdbc));
        assertEquals(java.util.List.of("existing"),
                jdbc.queryForList("SELECT marker FROM " + table + " WHERE id = 42", String.class));
    }

    private java.util.Map<String, String> tableDefinitions(JdbcTemplate jdbc) {
        var definitions = new java.util.TreeMap<String, String>();
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            definitions.put(table, jdbc.queryForObject("SHOW CREATE TABLE `" + table + "`",
                    (rs, row) -> rs.getString(2)));
        }
        return definitions;
    }

    @Test
    void paymentEmptyAndRestart() throws SQLException {
        var db = freshDatabase();
        assertEquals(3, composer.prepare("payment", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("payment", db).migrate().migrationsExecuted);
    }

    @Test
    void paymentUpgradePreservesOutboxReferenceAndAmount() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/payment")
                .target("1").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO ce_payment_outbox(aggregate_type,aggregate_id,event_type,payload) "
                + "VALUES ('payment','pay-1','created',JSON_OBJECT('minor',12345,'orderId','ord-1'))");
        String query = "SELECT id,aggregate_id,payload FROM ce_payment_outbox ORDER BY id";
        var before = jdbc.queryForList(query);
        assertEquals(1, before.size());
        assertEquals(2, composer.prepare("payment", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("payment", db).migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList(query));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM payment_ownership", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM refund_ownership", Integer.class));
    }

    @Test
    void paymentDomainUpgradeKeepsV4OwnershipAndTransactionAmounts() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/payment")
                .target("4").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO payment_ownership(payment_id,payment_no,tenant_id) VALUES (19,'p19','t1')");
        jdbc.update("INSERT INTO refund_ownership(refund_id,refund_no,payment_id,tenant_id)"
                + " VALUES (29,'r29',19,'t1')");
        String associations = "SELECT p.payment_no,r.refund_no,p.tenant_id FROM payment_ownership p "
                + "JOIN refund_ownership r ON p.payment_id=r.payment_id AND p.tenant_id=r.tenant_id";
        var before = jdbc.queryForList(associations);
        assertEquals(1, before.size());
        assertEquals(1, composer.prepare("payment", db).migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList(associations));
        jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status)"
                + " VALUES (19,'p19',12.34,'CNY','PENDING')");
        jdbc.update("INSERT INTO payment_transactions(payment_id,tx_no,type,status,amount,currency)"
                + " VALUES (19,'tx19','test','PENDING',12.34,'CNY')");
        assertEquals(0, composer.prepare("payment", db).migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payment_transactions t"
                + " JOIN payments p ON p.id=t.payment_id JOIN payment_ownership o ON o.payment_id=p.id"
                + " WHERE o.payment_no=p.payment_no AND t.amount=p.amount AND p.amount=12.34"
                + " AND t.currency=p.currency AND p.currency='CNY'", Integer.class));
    }

    @Test
    void paymentDoesNotAdoptLegacyTransactions() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/payment")
                .target("4").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE payment_transactions(id BIGINT PRIMARY KEY, sub_no VARCHAR(40))");
        assertThrows(IllegalStateException.class, () -> composer.prepare("payment", db));
        assertFalse(jdbc.queryForList("SHOW TABLES", String.class).contains("payments"));
    }

    @Test
    void untrackedCatalogRemainsUntouched() throws SQLException {
        var db = freshDatabase();
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE unrelated(id INT PRIMARY KEY)");
        assertThrows(IllegalStateException.class, () -> composer.prepare("payment", db));
        assertEquals(java.util.List.of("unrelated"), jdbc.queryForList("SHOW TABLES", String.class));
    }

    @Test
    void sameNamedV1FromPaymentCannotBeAdoptedByCommerce() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/payment")
                .target("1").load().migrate();
        var jdbc = new JdbcTemplate(db);
        String history = "SELECT version,script,checksum FROM flyway_schema_history";
        var before = jdbc.queryForList(history);
        var failure = assertThrows(org.flywaydb.core.api.exception.FlywayValidateException.class,
                () -> composer.prepare("commerce", db).migrate());
        assertTrue(failure.getMessage().contains("checksum mismatch"), failure::getMessage);
        assertEquals(before, jdbc.queryForList(history));
        assertFalse(jdbc.queryForList("SHOW TABLES", String.class).contains("order_ownership"));
    }

    @Test
    void integrationFreshCatalogAndRestartRequireCorrectOwner() throws SQLException {
        var db = freshDatabase();
        assertEquals(6, composer.prepare("integration", db).migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        assertEquals("integration", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals("application", jdbc.queryForObject("SELECT scope FROM ce_schema_owner", String.class));
        assertEquals(0, composer.prepare("integration", db).migrate().migrationsExecuted);
        jdbc.update("UPDATE ce_schema_owner SET owner='other' WHERE singleton_id=1");
        assertThrows(IllegalStateException.class, () -> composer.prepare("integration", db));
        assertEquals(6, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
    }

    @Test
    void integrationUpgradePreservesTransportLinksAndCursor() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/integration")
                .placeholders(java.util.Map.of("ce_application_owner", "integration", "ce_schema_scope", "application"))
                .target("5").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO reconciliation_tasks(id,task_code) VALUES(5,'task-5')");
        jdbc.update("INSERT INTO reconciliation_discrepancies(task_id,biz_no,platform_amount,channel_amount)"
                + " VALUES(5,'ref-5',10.01,9.99)");
        jdbc.update("INSERT INTO inbox_aggregate_versions(tenant_id,consumer_name,aggregate_source,"
                + "aggregate_id,last_version,last_event_id) VALUES('t','consumer','source','a',7,'e7')");
        String query = "SELECT t.task_code,d.biz_no,d.platform_amount,d.channel_amount"
                + " FROM reconciliation_tasks t JOIN reconciliation_discrepancies d ON t.id=d.task_id";
        var before = jdbc.queryForList(query);
        assertEquals(1, before.size());
        assertEquals(1, composer.prepare("integration", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("integration", db).migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList(query));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions"
                + " WHERE id IS NOT NULL AND updated_at IS NOT NULL AND last_version=7 AND last_event_id='e7'",
                Integer.class));
    }

    @Test
    void managementUpgradeDoesNotGrantOrAdoptExistingConfiguration() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/management")
                .placeholders(java.util.Map.of("ce_application_owner", "management", "ce_schema_scope", "application"))
                .target("4").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO config_entries(id,config_key,config_value,scope,version)"
                + " VALUES(14,'sample','unchanged','legacy',3)");
        jdbc.update("INSERT INTO roles(id,role_code,role_name) VALUES(8,'test','sample')");
        jdbc.update("INSERT INTO permissions(id,perm_code,perm_name) VALUES(9,'test','sample')");
        String query = "SELECT id,config_key,config_value,scope,version FROM config_entries";
        var before = jdbc.queryForList(query);
        assertEquals(1, before.size());
        assertEquals(3, composer.prepare("management", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("management", db).migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList(query));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM config_entry_ownership", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions", Integer.class));
        assertThrows(IllegalStateException.class, () -> composer.prepare("integration", db));
        assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
    }

    @Test
    void managementEmptyDatabaseDoesNotInstallTransactionTables() throws SQLException {
        var db = freshDatabase();
        assertEquals(7, composer.prepare("management", db).migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        var tables = jdbc.queryForList("SHOW TABLES", String.class);
        assertTrue(tables.containsAll(java.util.List.of("admin_audit_logs", "role_permissions", "config_history")));
        for (String forbidden : java.util.List.of("orders", "payments", "refunds", "payment_transactions",
                "message_audits", "cart_ownership", "order_ownership")) {
            assertFalse(tables.contains(forbidden), forbidden);
        }
        assertEquals(0, composer.prepare("management", db).migrate().migrationsExecuted);
    }

    private JdbcTemplate originalCommercePrefix(MysqlDataSource db) {
        Flyway.configure().dataSource(db).locations("classpath:db/ce-application/commerce")
                .target("27").load().migrate();
        return new JdbcTemplate(db);
    }

    @Test
    void commerceUpgradePreservesMainHistoryAndOrderLinks() throws SQLException {
        var db = freshDatabase();
        var jdbc = originalCommercePrefix(db);
        jdbc.update("INSERT INTO order_ownership(order_id,order_no,tenant_id) VALUES (7,'o7','tenant')");
        jdbc.update("INSERT INTO order_line_stock_snapshot(order_id,order_line_id,sku,reserved_quantity)"
                + " VALUES (7,91,'sku',2)");
        jdbc.update("INSERT INTO ce_outbox(aggregate_type,aggregate_id,event_type,payload)"
                + " VALUES ('order','7','created',JSON_OBJECT('minor',12345,'currency','CNY'))");
        String query = "SELECT o.order_no,o.tenant_id,l.order_line_id,l.sku,l.reserved_quantity,e.payload"
                + " FROM order_ownership o JOIN order_line_stock_snapshot l ON l.order_id=o.order_id"
                + " JOIN ce_outbox e ON e.aggregate_id=CAST(o.order_id AS CHAR)";
        var before = jdbc.queryForList(query);
        assertEquals(1, before.size());
        String history = "SELECT version,script,checksum FROM flyway_schema_history"
                + " WHERE installed_rank <= 4 ORDER BY installed_rank";
        var original = jdbc.queryForList(history);
        assertEquals(4, original.size());
        assertEquals(8, composer.prepare("commerce", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("commerce", db).migrate().migrationsExecuted);
        assertEquals(original, jdbc.queryForList(history));
        assertEquals(before, jdbc.queryForList(query));
    }

    @Test
    void refusesUntrackedEventTablesBeforeAnyDdl() throws SQLException {
        var db = freshDatabase();
        var jdbc = originalCommercePrefix(db);
        jdbc.execute("CREATE TABLE outbox_events(id BIGINT PRIMARY KEY)");
        assertThrows(IllegalStateException.class, () -> composer.prepare("commerce", db));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
    }

    @Test
    void refusesExistingOrderTablesBeforeAnyPendingDdl() throws SQLException {
        var db = freshDatabase();
        var jdbc = originalCommercePrefix(db);
        jdbc.execute("CREATE TABLE orders(id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO orders VALUES (42)");
        assertThrows(IllegalStateException.class, () -> composer.prepare("commerce", db));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
        assertEquals(42L, jdbc.queryForObject("SELECT id FROM orders", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables"
                + " WHERE table_schema=DATABASE() AND table_name='outbox_events'", Integer.class));
    }

    @Test
    void principalUpgradePreservesUnknownOwnershipAndEnforcesDigestLength() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-mysql/commerce")
                .target("38").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.update("INSERT INTO order_ownership(order_id,order_no,tenant_id) VALUES (7,'o7','Tenant')");
        jdbc.update("INSERT INTO cart_ownership(cart_id,tenant_id,customer_id,session_id)"
                + " VALUES (9,'Tenant',2,'opaque-session')");
        assertEquals(6, composer.prepare("commerce", db).migrate().migrationsExecuted);
        assertEquals(7L, jdbc.queryForObject("SELECT order_id FROM order_ownership"
                + " WHERE principal_key IS NULL AND order_no='o7'", Long.class));
        assertEquals(9L, jdbc.queryForObject("SELECT cart_id FROM cart_ownership WHERE principal_key IS NULL"
                + " AND customer_id=2 AND session_id='opaque-session'", Long.class));
        for (String table : java.util.List.of("cart_ownership", "order_ownership")) {
            assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> jdbc.update("UPDATE " + table + " SET principal_key=X'01'"));
            assertEquals(1, jdbc.update("UPDATE " + table + " SET principal_key=UNHEX(SHA2('fixture',256))"));
        }
        assertEquals(0, composer.prepare("commerce", db).migrate().migrationsExecuted);
        for (String table : java.util.List.of("cart_ownership", "order_ownership")) {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM " + table
                    + " WHERE principal_key=UNHEX(SHA2('fixture',256))", Integer.class));
        }
    }

    @Test
    void untrackedCartPrincipalColumnBlocksBeforeOrderAlter() throws SQLException {
        var db = freshDatabase();
        var jdbc = originalCommercePrefix(db);
        jdbc.execute("ALTER TABLE cart_ownership ADD COLUMN principal_key VARBINARY(32)");
        assertThrows(IllegalStateException.class, () -> composer.prepare("commerce", db));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns"
                + " WHERE table_schema=DATABASE() AND table_name='order_ownership'"
                + " AND column_name='principal_key'", Integer.class));
    }

    @Test
    void checkoutUpgradeKeepsLegacyReceiptsSeparate() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-mysql/commerce")
                .target("39").load().migrate();
        var jdbc = new JdbcTemplate(db);
        assertEquals(5, composer.prepare("commerce", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("commerce", db).migrate().migrationsExecuted);
        jdbc.queryForList("SELECT master_line_id, checkout_line_id FROM checkout_cart_lineage");
        jdbc.queryForList("SELECT cart_version, principal_key FROM checkout_quote_snapshot");
        jdbc.queryForList("SELECT quote_id, order_id FROM order_checkout_quote");
        jdbc.queryForList("SELECT * FROM scoped_command_receipts");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class));
    }

    @Test
    void untrackedCheckoutTableBlocksEntireUpgrade() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-mysql/commerce")
                .target("39").load().migrate();
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE scoped_command_receipt(id BIGINT PRIMARY KEY)");
        assertThrows(IllegalStateException.class, () -> composer.prepare("commerce", db));
        assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables"
                + " WHERE table_schema=DATABASE() AND table_name='checkout_cart_lineage'", Integer.class));
    }

    @Test
    void v43UpgradeDoesNotInferInvoiceRequests() throws SQLException {
        var db = freshDatabase();
        Flyway.configure().dataSource(db).locations("classpath:db/ce-mysql/commerce")
                .target("43").load().migrate();
        assertEquals(1, composer.prepare("commerce", db).migrate().migrationsExecuted);
        assertEquals(0, composer.prepare("commerce", db).migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM checkout_invoice_request", Integer.class));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO checkout_invoice_request(order_id,request_body) VALUES (42,JSON_OBJECT())"));
    }

    @Test
    void commerceEmptyAndRestart() throws SQLException {
        var db = freshDatabase();
        assertEquals(12, composer.prepare("commerce", db).migrate().migrationsExecuted);
        var jdbc = new JdbcTemplate(db);
        assertEquals(java.util.List.of("1", "22", "23", "27", "37", "38", "39", "40", "41", "42", "43", "44"),
                jdbc.queryForList("SELECT version FROM flyway_schema_history ORDER BY installed_rank", String.class));
        jdbc.update("INSERT INTO order_items(order_id,line_id,sku_id,qty,currency) VALUES (1,'line-A','sku',2,'CNY')");
        assertEquals("line-A", jdbc.queryForObject("SELECT line_id FROM order_items WHERE order_id=1", String.class));
        jdbc.queryForList("SELECT applicable_boutiques,review_status,display_status FROM campaigns");
        jdbc.queryForList("SELECT order_type,applied_campaign_no FROM orders");
        String insert = "INSERT INTO consumed_events(tenant_id,handler_name,event_id,event_type) "
                + "VALUES (?,?,'same-event','created')";
        jdbc.update(insert, "A", "handler");
        jdbc.update(insert, "B", "handler");
        jdbc.update(insert, "A", "other");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update(insert, "A", "handler"));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
        jdbc.queryForList("SELECT event_id,trace_id,aggregate_version,lease_token,lease_until FROM outbox_events");
        jdbc.queryForList("SELECT last_version,last_event_id FROM inbox_aggregate_versions");
        assertEquals(0, composer.prepare("commerce", db).migrate().migrationsExecuted);
    }
}
