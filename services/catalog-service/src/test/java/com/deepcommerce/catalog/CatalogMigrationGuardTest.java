package com.deepcommerce.catalog;

import java.math.BigDecimal;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CatalogMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final CatalogMigrationGuard guard = new CatalogMigrationGuard();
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
    void preservesCatalogRowsAndProductPrecisionAcrossRestarts() {
        migrateTo("3");
        db.update("INSERT INTO catalogs (id,status) VALUES (77,'ACTIVE')");
        guard.migrate(upgrade);
        assertThat(db.queryForObject("SELECT status FROM catalogs WHERE id=77", String.class)).isEqualTo("ACTIVE");
        assertThat(db.queryForList("SELECT * FROM products")).isEmpty();
        db.update("""
                INSERT INTO products (sku,name,price,spu_id,attributes)
                VALUES ('CAT-31','Sample',1234567890123456.78,'SPU-31','{}')
                """);
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(db.queryForObject("""
                SELECT price FROM products WHERE sku='CAT-31' AND spu_id='SPU-31' AND attributes='{}' AND version=0
                """, BigDecimal.class)).isEqualByComparingTo("1234567890123456.78");
        assertThatThrownBy(() -> db.update("INSERT INTO products(sku,name) VALUES ('CAT-31','duplicate')"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void refusesDifferentV2AndUntrackedProductsBeforeCreatingPlatformTables() {
        migrateTo("2");
        db.update("UPDATE flyway_schema_history SET script='V2__product_spu_attrs.sql' WHERE version='2'");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown Catalog V2");
        db.update("UPDATE flyway_schema_history SET script='V2__outbox.sql' WHERE version='2'");
        db.execute("CREATE TABLE products (sku VARCHAR(64) PRIMARY KEY)");
        db.update("INSERT INTO products VALUES ('LEGACY')");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("products");
        assertThat(db.queryForObject("SELECT sku FROM products", String.class)).isEqualTo("LEGACY");
        assertThat(db.queryForList("SHOW TABLES LIKE 'idempotency_records'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("2");
    }

    @Test
    void rejectsEventIndexCollisionBeforeCreatingProducts() {
        migrateTo("3");
        db.execute("ALTER TABLE outbox_events ADD INDEX idx_outbox_lease (id)");
        var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("idx_outbox_lease");
        assertThat(db.queryForList("SHOW TABLES LIKE 'products'")).isEmpty();
        assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
    }
}
