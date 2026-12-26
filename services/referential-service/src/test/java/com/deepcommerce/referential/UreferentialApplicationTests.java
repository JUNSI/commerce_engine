package com.deepcommerce.referential;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.referential.application.service.ReferentialService;
import com.deepcommerce.referential.application.service.ReferenceService;
import com.deepcommerce.referential.domain.entity.ReferentialEntry;
import com.deepcommerce.referential.domain.entity.CodeItem;
import com.deepcommerce.referential.domain.entity.CodeTable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UreferentialApplicationTests extends AbstractIntegrationTest {
    @Autowired ReferentialService referentials;
    @Autowired ReferenceService references;
    @Autowired ReferentialMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("6");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledReferentialsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO referentials(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE referentials");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE referentials")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM referentials WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void preservesExistingCodeRowsAndVersionsOnUpgrade() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("4").load().migrate();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO code_tables(table_code,description) VALUES ('TEST','Existing')");
            jdbc.update("INSERT INTO code_items(table_code,item_code,item_value) VALUES ('TEST','A','Before')");
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(jdbc.queryForObject("SELECT item_value FROM code_items WHERE version=0", String.class))
                    .isEqualTo("Before");
            assertThat(jdbc.queryForObject("SELECT description FROM code_tables WHERE version=0", String.class))
                    .isEqualTo("Existing");
        }
    }

    @Test
    void readsEntriesAndFiltersInactiveItemsByLocale() {
        var ref = references.create();
        assertThat(references.findById(ref.getId()).getId()).isEqualTo(ref.getId());
        var entry = new ReferentialEntry();
        entry.setCategory("Test");
        entry.setCode("ENTRY");
        entry.setActive(true);
        var id = referentials.create(entry).getId();
        assertThat(referentials.findByCategory("Test")).extracting(ReferentialEntry::getId).containsExactly(id);
        entry.setActive(false);
        entry.setValue("Updated");
        referentials.update(id, entry);
        assertThat(referentials.findByCategory("Test")).isEmpty();
        assertThat(referentials.findById(id).getValue()).isEqualTo("Updated");
        assertThat(assertThrows(DcException.class, () -> referentials.findById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
        var table = new CodeTable();
        table.setTableCode("TEST");
        table.setDescription("Example");
        referentials.createCodeTable(table);
        assertThat(referentials.findCodeTable("TEST").getDescription()).isEqualTo("Example");
        item("B", "en", 2, true);
        item("A", "en", 1, true);
        item("C", "en", 3, false);
        item("A", "fr", 1, true);
        assertThat(referentials.findCodeItems("TEST", "en")).extracting(CodeItem::getItemCode)
                .containsExactly("A", "B");
        assertThat(referentials.getCodeMap("TEST", "fr")).isEqualTo(Map.of("A", "fr-A"));
    }

    private void item(String code, String locale, int sort, boolean active) {
        var item = new CodeItem();
        item.setTableCode("TEST");
        item.setItemCode(code);
        item.setItemValue(locale + "-" + code);
        item.setLocale(locale);
        item.setSortOrder(sort);
        item.setActive(active);
        referentials.createCodeItem(item);
    }
}
