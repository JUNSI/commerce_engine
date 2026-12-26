package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommerceRuntimeMigrationTest {

    @Test
    void commerceMigrationsApplyOnEmptyDatabase() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:commerce_migration_test;DB_CLOSE_DELAY=-1;MODE=MySQL;DATABASE_TO_LOWER=TRUE");
        ds.setUsername("sa");
        ds.setPassword("");

        new ApplicationMigrationComposer().prepare("commerce", ds).migrate();

        JdbcTemplate jdbc = new JdbcTemplate(ds);
        List<String> tables = jdbc.queryForList(
            "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = 'public'", String.class);
        assertTrue(tables.contains("orders"), "orders table should exist: " + tables);
        assertTrue(tables.contains("order_items"));
        assertTrue(tables.contains("order_ownership"));
        assertTrue(tables.contains("outbox_events"));
        assertTrue(tables.contains("scoped_command_receipts"));
        assertTrue(tables.contains("ownership_records"));
        assertTrue(tables.contains("carts"), "carts table should exist: " + tables);
        assertTrue(tables.contains("cart_items"));
        assertTrue(tables.contains("cart_ownership"));
        assertTrue(tables.contains("cart_line_links"));
        assertTrue(tables.contains("order_risk_decisions"));
    }
}
