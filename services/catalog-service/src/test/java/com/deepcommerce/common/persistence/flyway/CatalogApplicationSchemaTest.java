package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.catalog.domain.entity.Product;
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
import java.time.Instant;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Actual Product entity against the Commerce application chain; only the injected map is test-narrowed. */
@Testcontainers
class CatalogApplicationSchemaTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("commerce_product_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationComposer composer;

    @BeforeEach
    void resetAndMigrateIsolatedApplicationCatalog() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses", "customer_consents", "social_bindings", "cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) {
            jdbc.execute("DROP TABLE IF EXISTS `" + dependent + "`");
        }
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        var fixture = new ApplicationMigrationManifest(new ClassPathResource("catalog-application-schema-fixture.yaml"));
        composer = new ApplicationMigrationComposer(fixture);
        composer.migrate("commerce", dataSource);
    }

    @Test
    void actualProductAndSharedEntitiesValidateWithNoSeededProducts() {
        var emf = entityManagerFactory();
        try {
            assertNotNull(emf.getObject().getMetamodel().entity(Product.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class));
            assertFalse(jdbc.queryForList("SHOW TABLES", String.class).contains("catalogs"));
            assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
            assertEquals("commerce", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        } finally {
            emf.destroy();
        }
    }

    @Test
    void actualProductRoundTripPreservesMoneyNullPriceAndSkuUniqueness() {
        var emf = entityManagerFactory();
        try {
            var em = emf.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                Product priced = product("FIXTURE-SKU-1", "测试商品", new BigDecimal("1234.56"));
                Product unpriced = product("FIXTURE-SKU-2", "unknown price fixture", null);
                em.persist(priced);
                em.persist(unpriced);
                em.getTransaction().commit();
                em.clear();
                assertEquals(new BigDecimal("1234.56"), em.find(Product.class, priced.getId()).getPrice());
                assertNull(em.find(Product.class, unpriced.getId()).getPrice());
            } finally {
                if (em.getTransaction().isActive()) em.getTransaction().rollback();
                em.close();
            }
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT INTO products(sku,name) VALUES('FIXTURE-SKU-1','duplicate fixture')"));
            var rows = jdbc.queryForList("SELECT * FROM products ORDER BY id");
            composer.migrate("commerce", dataSource);
            assertEquals(rows, jdbc.queryForList("SELECT * FROM products ORDER BY id"));
        } finally {
            emf.destroy();
        }
    }

    private Product product(String sku, String name, BigDecimal price) {
        Product product = new Product();
        product.setSku(sku);
        product.setName(name);
        product.setPrice(price);
        product.setSpuId("FIXTURE-SPU");
        product.setAttributes("{\"fixture\":true}");
        product.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        product.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return product;
    }

    private LocalContainerEntityManagerFactoryBean entityManagerFactory() {
        var emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(dataSource);
        emf.setPackagesToScan("com.deepcommerce.catalog.domain.entity", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        emf.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        emf.afterPropertiesSet();
        return emf;
    }
}
