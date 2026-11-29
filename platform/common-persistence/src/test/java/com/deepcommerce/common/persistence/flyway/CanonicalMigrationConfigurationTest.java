package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.AbstractDataSource;

import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

class CanonicalMigrationConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(FlywayConfig.class);

    @Test
    void legacyDefaultIsPreservedDuringBoundedFoundation() {
        context.run(c -> {
            assertThat(c).hasSingleBean(FlywayConfigurationCustomizer.class);
            assertThat(c).doesNotHaveBean(FlywayMigrationStrategy.class);
            assertThat(c).hasBean("flywayConfigurationCustomizer");
        });
    }

    @Test
    void explicitOwnerSelectsOnlyOneIsolatedCanonicalLocation() {
        context.withPropertyValues("ce.migrations.enabled=true", "ce.migrations.owner=store-service").run(c -> {
            assertThat(c).hasSingleBean(FlywayConfigurationCustomizer.class);
            assertThat(c).hasSingleBean(FlywayMigrationStrategy.class);
            var config = Flyway.configure();
            c.getBean(FlywayConfigurationCustomizer.class).customize(config);
            assertEquals(1, config.getLocations().length);
            assertEquals("classpath:db/ce-migration/store-service", config.getLocations()[0].getDescriptor());
            assertEquals("ce_schema_history", config.getTable());
            assertEquals("0", config.getBaselineVersion().toString());
            assertFalse(config.isBaselineOnMigrate());
            assertTrue(config.isCleanDisabled());
            assertTrue(config.isValidateOnMigrate());
            assertFalse(config.isOutOfOrder());
            assertEquals(0, config.getIgnoreMigrationPatterns().length);
        });
    }

    @Test
    void applicationNameCannotImplicitlyGrantOwnership() {
        context.withPropertyValues("ce.migrations.enabled=true", "spring.application.name=store-service").run(c ->
                assertThat(c).hasFailed());
    }

    @Test
    void unimplementedOwnerFailsAtConfigurationTime() {
        context.withPropertyValues("ce.migrations.enabled=true", "ce.migrations.owner=payment-service").run(c ->
                assertThat(c).hasFailed());
    }

    @Test
    void orderOwnerHasItsOwnIsolatedMigrationAndAdoptionMarker() {
        var config = Flyway.configure();
        CanonicalMigrationManifest.configure(config, "order-service");
        assertEquals("classpath:db/ce-migration/order-service", config.getLocations()[0].getDescriptor());
        assertEquals("verified_order_v1_adoption", config.getBaselineDescription());
        assertNotEquals(CanonicalMigrationManifest.STORE_V1_CHECKSUM, CanonicalMigrationManifest.ORDER_V1_CHECKSUM);
    }

    @Test
    void laterUnsafeCustomizerCannotReenableAutomaticBaseline() {
        var config = Flyway.configure();
        CanonicalMigrationManifest.configure(config, "store-service");
        config.baselineOnMigrate(true);
        assertRejectedBeforeDatabaseAccess(config);
    }

    @Test
    void laterInitSqlCannotRunBeforePreflight() {
        var config = Flyway.configure();
        CanonicalMigrationManifest.configure(config, "store-service");
        config.initSql("CREATE TABLE should_never_run(id BIGINT)");
        assertRejectedBeforeDatabaseAccess(config);
    }

    private void assertRejectedBeforeDatabaseAccess(FluentConfiguration config) {
        // Flyway 9 attempts database-type detection in dataSource(ds), tolerating SQLException.
        // Deny every connection. After setup, the strategy must reject without another attempt.
        var ds = new ForbiddenDataSource();
        Flyway flyway = config.dataSource(ds).load();
        int setupConnections = ds.connections;
        var failure = assertThrows(IllegalStateException.class,
                () -> new CanonicalMigrationStrategy("store-service").migrate(flyway));
        assertTrue(failure.getMessage().startsWith("Unsafe canonical Flyway configuration"));
        assertNull(failure.getCause());
        assertEquals(setupConnections, ds.connections, "strategy opened a connection before rejecting configuration");
    }

    private static final class ForbiddenDataSource extends AbstractDataSource {
        private int connections;

        @Override
        public Connection getConnection() throws SQLException {
            connections++;
            throw new SQLException("Unit fixture forbids every JDBC connection");
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return getConnection();
        }
    }
}
