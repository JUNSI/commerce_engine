package com.deepcommerce.address;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.address.application.service.AddressService;
import com.deepcommerce.address.domain.entity.Address;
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
class UaddressApplicationTests extends AbstractIntegrationTest {
    @Autowired AddressService addresses;
    @Autowired AddressMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledAddressesBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO addresss(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE addresss");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE addresss")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM addresss WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void switchingDefaultIsScopedToCustomerAndAddressType() {
        var first = create("TEST-A", "SHIPPING", true);
        var second = create("TEST-A", "SHIPPING", false);
        var other = create("TEST-B", "SHIPPING", true);
        var billing = create("TEST-A", "BILLING", true);
        addresses.setDefault(second.getId());
        assertThat(addresses.findById(first.getId()).getIsDefault()).isFalse();
        assertThat(addresses.findDefaultAddress("TEST-A", "SHIPPING").getId()).isEqualTo(second.getId());
        assertThat(addresses.findDefaultAddress("TEST-B", "SHIPPING").getId()).isEqualTo(other.getId());
        assertThat(addresses.findDefaultAddress("TEST-A", "BILLING").getId()).isEqualTo(billing.getId());
        assertThat(addresses.findByCustomer("TEST-A", "SHIPPING")).extracting(Address::getId)
                .containsExactlyInAnyOrder(first.getId(), second.getId());
        addresses.delete(first.getId());
        assertThat(addresses.findByCustomer("TEST-A", "SHIPPING")).extracting(Address::getId)
                .containsExactly(second.getId());
    }

    @Test
    void reloadsNormalizedAddressAndCoordinatesByOriginalNumber() {
        var original = create("TEST-C", "SHIPPING", false);
        var update = new Address();
        update.setStreet("  Test   street  ");
        update.setDetail("  Unit   2 ");
        update.setLatitude(new BigDecimal("30.12345678"));
        update.setLongitude(new BigDecimal("120.12345678"));
        addresses.update(original.getId(), update);
        addresses.normalize(original.getId());
        var saved = addresses.findByAddressNo(original.getAddressNo());
        assertThat(saved.getCustomerId()).isEqualTo("TEST-C");
        assertThat(saved.getStreet()).isEqualTo("Test street");
        assertThat(saved.getDetail()).isEqualTo("Unit 2");
        assertThat(saved.getLatitude()).isEqualByComparingTo("30.12345678");
        assertThat(saved.getLongitude()).isEqualByComparingTo("120.12345678");
        assertThat(assertThrows(DcException.class, () -> addresses.findById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }

    private Address create(String customer, String type, boolean primary) {
        var address = new Address();
        address.setCustomerId(customer);
        address.setType(type);
        address.setIsDefault(primary);
        address.setRecipientName("Test recipient");
        address.setPhone("00000000000");
        address.setProvince("Test province");
        address.setCity("Test city");
        address.setStreet("Test street");
        address.setDetail("Unit 1");
        return addresses.create(address);
    }
}
