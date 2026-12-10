package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Actual Cart/CartItem persistence on the Commerce chain; no OMS or business-service simulator. */
@Testcontainers
class CartApplicationSchemaTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("commerce_cart_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationComposer composer;

    @BeforeEach
    void resetAndMigrateIsolatedApplicationCatalog() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        // The sole mapped FK's dependent table is removed before its parent.
        jdbc.execute("DROP TABLE IF EXISTS cart_items");
        for (String dependent : List.of("checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        var fixture = new ApplicationMigrationManifest(new ClassPathResource("cart-application-schema-fixture.yaml"));
        composer = new ApplicationMigrationComposer(fixture);
        composer.migrate("commerce", dataSource);
    }

    @Test
    void actualCartAndCartItemMappingsValidateWithoutRuntimeSeeds() {
        var emf = entityManagerFactory();
        try {
            assertNotNull(emf.getObject().getMetamodel().entity(Cart.class));
            assertNotNull(emf.getObject().getMetamodel().entity(CartItem.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM carts", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM cart_items", Integer.class));
            assertEquals(34,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        } finally { emf.destroy(); }
    }

    @Test
    void actualCascadeRoundTripPreservesRelationshipTextMoneyUnknownsAndConstraints() {
        var emf = entityManagerFactory();
        try {
            var em = emf.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                Cart cart = new Cart();
                cart.setCartNo("FIXTURE-CART-1");
                cart.setTotalAmount("1234.5600");
                cart.setCurrency("CNY");
                cart.setConsents("{\"fixture\":\"unknown\"}");
                cart.setShippingAddressSnapshot("{\"address\":\"测试地址\"}");
                cart.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
                cart.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
                CartItem item = item(cart, "FIXTURE-LINE-1", "617.2800");
                item.setStockHoldId("OMS-REFERENCE-FIXTURE");
                cart.getItems().add(item);
                cart.getItems().add(item(cart, "FIXTURE-LINE-2", null));
                em.persist(cart);
                em.getTransaction().commit();
                em.clear();
                Cart loaded = em.find(Cart.class, cart.getId());
                assertEquals("1234.5600", loaded.getTotalAmount());
                assertEquals(cart.getConsents(), loaded.getConsents());
                assertEquals(cart.getShippingAddressSnapshot(), loaded.getShippingAddressSnapshot());
                assertNull(loaded.getGuest());
                assertEquals(2, loaded.getItems().size());
                assertEquals("617.2800", loaded.getItems().get(0).getUnitPriceAmount());
                assertEquals("OMS-REFERENCE-FIXTURE", loaded.getItems().get(0).getStockHoldId());
                assertEquals(loaded.getId(), loaded.getItems().get(0).getCart().getId());
                assertNull(loaded.getItems().get(1).getUnitPriceAmount());
                assertNull(loaded.getItems().get(1).getNdsk());
            } finally {
                if (em.getTransaction().isActive()) em.getTransaction().rollback();
                em.close();
            }
            long originalId = jdbc.queryForObject("SELECT id FROM carts WHERE cart_no='FIXTURE-CART-1'", Long.class);
            String insertOwnership = "INSERT INTO cart_ownership"
                    + "(cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,version,cart_no)"
                    + " VALUES(?,'fixture-tenant','fixture-maison','fixture-market','fixture-seller',0,'FIXTURE-CART-1')";
            jdbc.update(insertOwnership, originalId);
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            var duplicate = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> transaction.executeWithoutResult(status -> {
                        jdbc.update("INSERT INTO carts(id,cart_no) VALUES(99001,'FIXTURE-CART-1')");
                        jdbc.update(insertOwnership, 99001L);
                    }));
            assertTrue(duplicate.getMessage().contains("uk_cart_tenant_number"));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE cart_no='FIXTURE-CART-1'", Integer.class));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT INTO cart_items(cart_id,line_id) VALUES(999999,'ORPHAN-FIXTURE')"));
            var carts = jdbc.queryForList("SELECT * FROM carts ORDER BY id");
            var items = jdbc.queryForList("SELECT * FROM cart_items ORDER BY id");
            composer.migrate("commerce", dataSource);
            assertEquals(carts, jdbc.queryForList("SELECT * FROM carts ORDER BY id"));
            assertEquals(items, jdbc.queryForList("SELECT * FROM cart_items ORDER BY id"));
        } finally { emf.destroy(); }
    }

    private CartItem item(Cart cart, String lineId, String price) {
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setLineId(lineId);
        item.setSkuId("SKU-FIXTURE");
        item.setQty(2);
        item.setUnitPriceAmount(price);
        item.setUnitPriceCurrency("CNY");
        item.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        item.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return item;
    }

    private LocalContainerEntityManagerFactoryBean entityManagerFactory() {
        var emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(dataSource);
        emf.setPackagesToScan("com.deepcommerce.cart.domain.entity", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        emf.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        emf.afterPropertiesSet();
        return emf;
    }
}
