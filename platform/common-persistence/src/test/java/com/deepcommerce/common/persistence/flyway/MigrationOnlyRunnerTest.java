package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MigrationOnlyRunnerTest {

    @AfterEach
    void clearProperties() {
        System.clearProperty("ce.db.migration.only");
        System.clearProperty("spring.datasource.url");
        System.clearProperty("spring.datasource.username");
        System.clearProperty("spring.datasource.password");
        System.clearProperty("spring.datasource.driver-class-name");
    }

    @Test
    void detectsMigrationOnlyModeFromSystemProperty() {
        assertFalse(MigrationOnlyRunner.shouldRun());
        System.setProperty("ce.db.migration.only", "true");
        assertTrue(MigrationOnlyRunner.shouldRun());
    }

    @Test
    void runsOwnerMigrationsWithoutSpringContext() {
        System.setProperty("spring.datasource.url", "jdbc:h2:mem:migration_only_runner;MODE=MySQL;DB_CLOSE_DELAY=-1");
        System.setProperty("spring.datasource.username", "sa");
        System.setProperty("spring.datasource.password", "");
        System.setProperty("spring.datasource.driver-class-name", "org.h2.Driver");

        MigrateResult result = MigrationOnlyRunner.run("integration");

        assertTrue(result.success);
        assertTrue(result.migrationsExecuted >= 10);
    }
}
