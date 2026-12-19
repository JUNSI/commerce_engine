package com.deepcommerce.delivery;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.delivery.application.service.DeliveryMethodService;
import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UdeliveryApplicationTests extends AbstractIntegrationTest {
    @Autowired DeliveryMethodService methods;
    @Autowired DeliveryMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledDeliveryMethodsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO deliverys(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE deliverys");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE deliverys")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM deliverys WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void rejectsMissingMethodCodeBeforeSaving() {
        var method = new DeliveryMethod();
        for (String code : new String[]{null, " "}) {
            method.setMethodCode(code);
            assertThat(assertThrows(DcException.class, () -> methods.create(method)).getErrorCode())
                    .isEqualTo(DcErrorCode.INVALID_REQUEST);
            assertThat(method.getId()).isNull();
        }
    }

    @Test
    void readsExactRatesAndExcludesDisabledMethodsFromCountryAndExpressLists() {
        var method = new DeliveryMethod();
        method.setMethodCode("TEST-FEE");
        method.setProvider("self");
        method.setName("Standard");
        method.setType("standard");
        method.setCountryCode("CN");
        method.setBaseFee(new BigDecimal("5.20"));
        method.setWeightFeeRate(new BigDecimal("1.0025"));
        method.setFreeThreshold(new BigDecimal("100.00"));
        var id = methods.create(method).getId();
        assertThat(methods.findByMethodCode("TEST-FEE").getWeightFeeRate()).isEqualByComparingTo("1.0025");
        assertThat(methods.calculateShippingFee(id, new BigDecimal("99.99"), new BigDecimal("2")))
                .isEqualByComparingTo("7.21");
        assertThat(methods.calculateShippingFee(id, new BigDecimal("100.00"), new BigDecimal("2")))
                .isEqualByComparingTo("0");
        assertThat(methods.calculateShippingFee(id, BigDecimal.ONE, null)).isEqualByComparingTo("5.20");
        method.setExpress(true);
        method.setPickupSupported(true);
        method.setEstimatedDaysMin(2);
        method.setEstimatedDaysMax(4);
        method.setMaxWeightKg(new BigDecimal("5.25"));
        methods.update(id, method);
        var current = methods.findById(id);
        assertThat(current.getPickupSupported()).isTrue();
        assertThat(current.getMaxWeightKg()).isEqualByComparingTo("5.25");
        assertThat(methods.findActiveByCountry("CN")).extracting(DeliveryMethod::getId).contains(id);
        assertThat(methods.findActiveByCountry("FR")).isEmpty();
        assertThat(methods.findExpressMethods()).extracting(DeliveryMethod::getId).contains(id);
        methods.delete(id);
        assertThat(methods.findActiveByCountry("CN")).isEmpty();
        assertThat(methods.findExpressMethods()).isEmpty();
        assertThat(methods.findById(id).getStatus()).isEqualTo("INACTIVE");
    }
}
