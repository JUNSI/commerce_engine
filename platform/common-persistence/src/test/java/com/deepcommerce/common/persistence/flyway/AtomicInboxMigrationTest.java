package com.deepcommerce.common.persistence.flyway;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates that the atomic inbox/outbox migration scripts contain expected DDL.
 */
class AtomicInboxMigrationTest {

    @Test
    void v28InboxMigrationExists() {
        Path migration = Paths.get("src/main/resources/db/ce-application/commerce/V28__inbox_enhancements.sql");
        assertTrue(Files.exists(migration), "V28 inbox migration must exist");
    }

    @Test
    void v29OutboxMigrationExists() {
        Path migration = Paths.get("src/main/resources/db/ce-application/commerce/V29__outbox_enhancements.sql");
        assertTrue(Files.exists(migration), "V29 outbox migration must exist");
    }

    @Test
    void v29MigrationContainsInboxAggregateVersions() throws IOException {
        Path migration = Paths.get("src/main/resources/db/ce-application/commerce/V29__outbox_enhancements.sql");
        assertTrue(Files.exists(migration), "V29 migration must exist");
        String content = Files.readString(migration);
        assertTrue(content.toLowerCase().contains("inbox_aggregate_versions"),
            "Migration must create inbox_aggregate_versions table");
    }

    @Test
    void v29MigrationContainsLeaseColumns() throws IOException {
        Path migration = Paths.get("src/main/resources/db/ce-application/commerce/V29__outbox_enhancements.sql");
        assertTrue(Files.exists(migration), "V29 migration must exist");
        String content = Files.readString(migration);
        assertTrue(
            content.toLowerCase().contains("lease_token") && content.toLowerCase().contains("lease_until"),
            "Migration must contain lease columns for outbox competition"
        );
    }
}
