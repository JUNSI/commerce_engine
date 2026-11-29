package com.deepcommerce.order;

import com.deepcommerce.common.persistence.flyway.CanonicalMigrationManifest;
import com.deepcommerce.common.persistence.flyway.CanonicalMigrationStrategy;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Actual entity validation; remote-service/application startup remains a separate gate. */
@Testcontainers
class OrderCanonicalSchemaValidationTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("order_orm_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDisposableDatabase() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String table : jdbc.queryForList("SHOW TABLES", String.class)) {
            jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
        }
    }

    @Test
    void actualOrderAndSharedEntitiesValidateAfterCleanInitialization() {
        migrateAndValidate();
    }

    @Test
    void actualOrderAndSharedEntitiesValidateAfterV1Adoption() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/legacy-reference/order-service").load().migrate();
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES(73,'LEGACY-73','WEB','CONFIRMED',12.34,'CNY')");
        jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,line_total,currency) VALUES(74,73,1,'SKU-74',1,12.34,'CNY')");
        var before = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        migrateAndValidate();
        assertEquals(new java.math.BigDecimal("12.34"), jdbc.queryForObject("SELECT total_amount FROM orders WHERE id=73", java.math.BigDecimal.class));
        assertEquals(73L, jdbc.queryForObject("SELECT order_id FROM order_items WHERE id=74", Long.class));
        assertEquals(before, jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank"));
    }

    private void migrateAndValidate() {
        var config = Flyway.configure().dataSource(dataSource);
        CanonicalMigrationManifest.configure(config, "order-service");
        new CanonicalMigrationStrategy("order-service").migrate(config.load());
        var emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(dataSource);
        emf.setPackagesToScan("com.deepcommerce.order.domain.entity", "com.deepcommerce.platform.idempotency",
                "com.deepcommerce.platform.outbox", "com.deepcommerce.platform.consumer", "com.deepcommerce.platform.dlq");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        emf.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            emf.afterPropertiesSet();
            assertNotNull(emf.getObject());
        } finally {
            emf.destroy();
        }
    }
}
