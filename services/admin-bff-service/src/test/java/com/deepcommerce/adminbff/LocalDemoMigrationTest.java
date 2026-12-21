package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.application.CrmMockWiringRunner;
import com.deepcommerce.adminbff.application.DataSeeder;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Only exercise the opt-in local fixtures in a new, disposable schema without external clients. */
@Testcontainers
@ActiveProfiles("local")
@DataJpaTest(showSql = false, properties = {
        "ce.admin.local-demo.enabled=true",
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MySQLDialect",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({AdminBffMigrationGuard.class, DataSeeder.class, CrmMockWiringRunner.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LocalDemoMigrationTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void demoOrdersBalanceAndHistoryMatchesTheLastStatus() {
        assertThat(count("orders")).isEqualTo(8);
        assertThat(jdbc.queryForList("""
                SELECT o.order_no FROM orders o LEFT JOIN order_items i ON i.order_id=o.id
                GROUP BY o.id, o.order_no, o.total_amount
                HAVING COUNT(i.id)=0 OR SUM(i.quantity*i.unit_price)<>o.total_amount
                   OR SUM(i.line_total)<>o.total_amount
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT o.order_no FROM orders o
                WHERE NOT EXISTS (SELECT 1 FROM order_status_history h WHERE h.order_id=o.id
                    AND h.to_status=o.status AND h.id=(SELECT MAX(id) FROM order_status_history WHERE order_id=o.id))
                """, String.class)).isEmpty();
    }

    @Test
    void demoPaymentsAndStepsRetainTheirParentReferences() {
        assertThat(count("payments")).isPositive();
        assertThat(count("payment_transactions")).isPositive();
        assertThat(count("saga_step_logs")).isPositive();
        assertThat(jdbc.queryForList("""
                SELECT p.payment_no FROM payments p LEFT JOIN orders o ON o.order_no=p.order_no
                WHERE o.id IS NULL OR o.total_amount<>p.amount OR o.currency<>p.currency
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT t.tx_no FROM payment_transactions t LEFT JOIN payments p ON t.payment_id=p.id
                WHERE p.id IS NULL OR t.currency<>p.currency
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT l.id FROM saga_step_logs l LEFT JOIN saga_instances s ON s.id=l.saga_instance_id
                WHERE s.id IS NULL
                """, Long.class)).isEmpty();
    }

    @Test
    void demoCrmUsesOnlyItsLocalEndpointFromFirstStartup() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM adapters WHERE vendor='crm-webpower'
                AND base_url='http://mock-crm:8082' AND endpoint_url='http://mock-crm:8082'
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    @Transactional
    void mockNameInPathCannotLeaveAnExternalHostConfigured(
            @Autowired CrmMockWiringRunner wiring, @Autowired jakarta.persistence.EntityManager manager) {
        jdbc.update("""
                UPDATE adapters SET base_url='https://outside.invalid', endpoint_url='https://outside.invalid/mock-crm'
                WHERE vendor='crm-webpower'
                """);
        wiring.run();
        manager.flush();
        assertThat(jdbc.queryForObject("SELECT endpoint_url FROM adapters WHERE vendor='crm-webpower'", String.class))
                .isEqualTo("http://mock-crm:8082");
        assertThat(jdbc.queryForObject("SELECT base_url FROM adapters WHERE vendor='crm-webpower'", String.class))
                .isEqualTo("http://mock-crm:8082");
    }

    @Test
    void repeatedInitializationPreservesRowsAndCannotPublishDemoEvents(
            @Autowired DataSeeder seeder, @Autowired CrmMockWiringRunner wiring, @Autowired Flyway flyway) {
        var tables = List.of("orders", "order_items", "order_status_history", "payments", "payment_transactions",
                "saga_instances", "saga_step_logs", "adapters", "feature_flags");
        var counts = tables.stream().map(this::count).toList();
        assertThat(counts).allMatch(n -> n > 0);
        var keys = jdbc.queryForList("SELECT id, order_no, status, total_amount FROM orders ORDER BY id");
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        seeder.run();
        wiring.run();
        assertThat(tables.stream().map(this::count).toList()).isEqualTo(counts);
        assertThat(jdbc.queryForList("SELECT id, order_no, status, total_amount FROM orders ORDER BY id")).isEqualTo(keys);
        assertThat(count("outbox_events")).isZero();
        assertThat(count("consumed_events")).isZero();
        assertThat(count("idempotency_records")).isZero();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
