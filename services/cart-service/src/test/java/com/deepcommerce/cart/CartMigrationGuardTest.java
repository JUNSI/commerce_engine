package com.deepcommerce.cart;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CartMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final CartMigrationGuard guard = new CartMigrationGuard();
    private Flyway upgrade;
    private JdbcTemplate db;

    @BeforeEach
    void setup() {
        var config = Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        config.cleanDisabled(false).load().clean();
        upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
        db = new JdbcTemplate(config.getDataSource());
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(upgrade.getConfiguration().getDataSource()).target(version).load().migrate();
    }

    @Test
    void upgradesPlatformHistoryAndPreservesLinesOwnershipAndSnapshotsAcrossRestart() {
        migrateTo("3");
        guard.migrate(upgrade);
        db.update("""
                INSERT INTO carts(id,cart_no,cart_status,total_amount,shipping_address_snapshot,version)
                VALUES (1,'C1','ACTIVE','12.30',JSON_OBJECT('city','Paris'),4)
                """);
        db.update("INSERT INTO cart_ownership(cart_id,tenant_id,market_id) VALUES (1,'tenant-a','FR')");
        db.update("""
                INSERT INTO cart_items(cart_id,line_id,qty,unit_price_amount,unit_price_currency,version)
                VALUES (1,'L1',3,'4.10','EUR',2)
                """);
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM carts c JOIN cart_items i ON c.id=i.cart_id
                JOIN cart_ownership o ON c.id=o.cart_id
                WHERE c.cart_no='C1' AND c.version=4 AND i.line_id='L1' AND i.qty=3 AND i.version=2
                  AND o.tenant_id='tenant-a' AND o.market_id='FR' AND c.total_amount='12.30'
                  AND i.unit_price_amount='4.10' AND i.unit_price_currency='EUR'
                  AND c.shipping_address_snapshot->>'$.city'='Paris'
                """, Integer.class)).isOne();
        assertThatThrownBy(() -> db.update("INSERT INTO carts(cart_no) VALUES ('C1')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO cart_ownership(cart_id,tenant_id) VALUES (1,'tenant-b')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO cart_items(cart_id) VALUES (99)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsUnownedCartAndLateIndexCollisionBeforeAnyEventDdl() {
        migrateTo("1");
        db.update("INSERT INTO carts(id) VALUES (77)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
        assertThat(db.queryForObject("SELECT id FROM carts", Long.class)).isEqualTo(77L);
        db.execute("CREATE INDEX idx_cart_status ON carts(id)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("idx_cart_status");
        assertThat(db.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("1");
    }

    @Test
    void refusesAlternateHistoriesAndOrphanRowsBeforeAddingLineTables() {
        migrateTo("3");
        for (String script : new String[]{"V2__cart_checkout_fields.sql", "V3__cart_domain_tables.sql"}) {
            var version = script.substring(1, 2);
            String original = db.queryForObject("SELECT script FROM flyway_schema_history WHERE version=?",
                    String.class, version);
            db.update("UPDATE flyway_schema_history SET script=? WHERE version=?", script, version);
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown Cart V" + version);
            db.update("UPDATE flyway_schema_history SET script=? WHERE version=?", original, version);
            assertThat(db.queryForList("SHOW COLUMNS FROM carts LIKE 'shipping_address'")).isEmpty();
        }
        migrateTo("5");
        db.update("INSERT INTO cart_item_services(cart_item_id,service_type) VALUES (99,'test')");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
        assertThat(db.queryForList("SHOW TABLES LIKE 'cart_items'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("5");
    }
}
