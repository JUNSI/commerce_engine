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
    void requiresExactAssignedNumberAndPinnedReleaseForStandaloneEvents() {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        new OrderMigrationGuard().migrate(Flyway.configure().dataSource(ds).load());
        var jdbc = new JdbcTemplate(ds);
        var facts = new com.deepcommerce.order.application.service.StandaloneOrderFacts(jdbc, "order-service");
        jdbc.update("""
                INSERT INTO orders (id,order_no,channel,status,total_amount,currency,version)
                VALUES (42,'Ord-42','WEB','DRAFT',123.45,'CNY',7)
                """);
        jdbc.update("""
                INSERT INTO order_ownership (order_id,order_no,tenant_id,maison_id,market_id,
                    selling_entity_id,principal_key,creation_trace_id)
                VALUES (42,'Ord-42','Tenant-A','Maison','CN','Seller',UNHEX(SHA2('buyer',256)),'trace42')
                """);
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));
        tx.executeWithoutResult(status -> {
            assertThatThrownBy(() -> facts.forAggregate("order", "Ord-42")).isInstanceOf(IllegalStateException.class);
            jdbc.update("UPDATE order_ownership SET creation_release_id='release-v1' WHERE order_id=42");
            var origin = facts.forAggregate("order", "Ord-42");
            assertThat(origin.releaseId()).isEqualTo("release-v1");
            assertThat(origin.traceId()).isEqualTo("trace42");
            assertThat(origin.aggregateVersion()).isEqualTo(7L);
            assertThat(origin.tenantId()).isEqualTo("Tenant-A");
            assertThat(origin.bizKey()).isEqualTo("Ord-42");
            assertThatThrownBy(() -> facts.forAggregate("cart", "Ord-42")).isInstanceOf(IllegalArgumentException.class);
            jdbc.update("UPDATE order_ownership SET order_no='ord-42' WHERE order_id=42");
            assertThatThrownBy(() -> facts.forAggregate("order", "Ord-42")).isInstanceOf(IllegalStateException.class);
            jdbc.update("UPDATE order_ownership SET order_no='Ord-42',principal_key=NULL WHERE order_id=42");
            assertThatThrownBy(() -> facts.forAggregate("order", "Ord-42"))
                    .isInstanceOf(org.springframework.dao.EmptyResultDataAccessException.class);
        });
    }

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
