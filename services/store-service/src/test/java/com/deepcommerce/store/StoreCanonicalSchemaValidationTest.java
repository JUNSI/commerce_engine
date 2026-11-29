package com.deepcommerce.store;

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
class StoreCanonicalSchemaValidationTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("store_orm_fixture");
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
    void actualStoreAndSharedEntitiesValidateAfterCleanInitialization() {
        migrateAndValidate();
    }

    @Test
    void actualStoreAndSharedEntitiesValidateAfterV1Adoption() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/legacy-reference/store-service").load().migrate();
        jdbc.update("INSERT INTO stores(id,status) VALUES(73,'ACTIVE')");
        var before = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        migrateAndValidate();
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM stores WHERE id=73", String.class));
        assertEquals(before, jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank"));
    }

    private void migrateAndValidate() {
        var config = Flyway.configure().dataSource(dataSource);
        CanonicalMigrationManifest.configure(config, "store-service");
        new CanonicalMigrationStrategy("store-service").migrate(config.load());
        var emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(dataSource);
        emf.setPackagesToScan("com.deepcommerce.store.domain.entity", "com.deepcommerce.platform.idempotency",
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
