package com.deepcommerce.order;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class OrderMigrationGuardTest {
    @Container
    final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @Test
    void refusesDestructiveUpgradeBeforeChangingHistoryOrReceipts() {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(ds).target("3").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO order_idempotency(biz_key,order_id) VALUES ('historical',42)");
        var upgrade = Flyway.configure().dataSource(ds).load();
        assertThatThrownBy(() -> new OrderMigrationGuard().migrate(upgrade))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("pre-V4");
        assertThat(jdbc.queryForObject("SELECT order_id FROM order_idempotency"
                + " WHERE biz_key='historical'", Long.class)).isEqualTo(42L);
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("3");
    }

    @Test
    void upgradesV7WithoutInventingOwnershipOrLosingHistory() {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(ds).target("7").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO order_status_history(order_id,to_status,change_reason) VALUES (42,'PAID','reason')");
        jdbc.update("INSERT INTO order_idempotency(biz_key,order_no,order_id) VALUES ('old','ORD',42)");
        jdbc.update("INSERT INTO order_items(order_id,line_id,sku_id,qty) VALUES (42,2147483647,'old',1)");
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name) VALUES ('evt','type','handler')");
        var upgrade = Flyway.configure().dataSource(ds).load();
        var guard = new OrderMigrationGuard();
        guard.migrate(upgrade);
        guard.migrate(upgrade);
        jdbc.update("INSERT INTO order_items(order_id,line_id,sku_id,qty) VALUES (42,'line-007','new',1)");
        assertThat(jdbc.queryForList("SELECT line_id FROM order_items WHERE order_id=42 ORDER BY id", String.class))
                .containsExactly("2147483647", "line-007");
        assertThat(jdbc.queryForObject("SELECT reason FROM order_status_history WHERE order_id=42", String.class))
                .isEqualTo("reason");
        assertThat(jdbc.queryForObject("SELECT order_no FROM order_idempotency WHERE biz_key='old'", String.class))
                .isEqualTo("ORD");
        assertThat(jdbc.queryForObject("SELECT event_id FROM consumed_events WHERE tenant_id IS NULL",
                String.class)).isEqualTo("evt");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership", Integer.class)).isZero();
    }
}
