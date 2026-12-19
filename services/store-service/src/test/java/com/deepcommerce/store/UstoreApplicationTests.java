package com.deepcommerce.store;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.store.application.service.StoreService;
import com.deepcommerce.store.domain.entity.Store;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UstoreApplicationTests extends AbstractIntegrationTest {
    @Autowired StoreService stores;
    @Autowired StoreMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledStoresBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO stores(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE stores");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE stores")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM stores WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();

            jdbc.execute("ALTER TABLE stores ADD COLUMN opening_hours TEXT");
            var partial = jdbc.queryForMap("SHOW CREATE TABLE stores");
            assertThat(assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade)))
                    .hasMessageContaining("Untracked Store columns");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE stores")).isEqualTo(partial);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void countrySearchExcludesInactiveStoresAfterUpdate() {
        var store = new Store();
        store.setBoutiqueCode("S-001");
        store.setName("Fixture");
        store.setStatus("ACTIVE");
        store.setCountry("FR");
        store.setActive(true);
        var id = stores.create(store).getId();
        assertThat(stores.findByCountry("FR")).extracting(Store::getId).containsExactly(id);
        assertThat(stores.findByCountry("GB")).isEmpty();

        var patch = new Store();
        patch.setName("Updated");
        patch.setAddress("Test address");
        patch.setOpeningHours("09:00-18:00");
        patch.setPickup(true);
        patch.setBsaod(true);
        patch.setLeadTime(2);
        patch.setServices("PICKUP");
        patch.setActive(false);
        patch.setStatus("INACTIVE");
        stores.update(id, patch);
        var current = stores.findById(id);
        assertThat(current.getBoutiqueCode()).isEqualTo("S-001");
        assertThat(current.getName()).isEqualTo("Updated");
        assertThat(current.getOpeningHours()).isEqualTo("09:00-18:00");
        assertThat(current.isPickup()).isTrue();
        assertThat(current.isBsaod()).isTrue();
        assertThat(current.getLeadTime()).isEqualTo(2);
        assertThat(current.getServices()).isEqualTo("PICKUP");
        assertThat(current.getAddress()).isEqualTo("Test address");
        assertThat(stores.findByCountry("FR")).isEmpty();
        assertThat(stores.findByStatus("INACTIVE")).extracting(Store::getId).containsExactly(id);
        assertThat(stores.list(PageRequest.of(0, 5)).getTotalElements()).isOne();
        assertThat(assertThrows(DcException.class, () -> stores.findById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }
}
