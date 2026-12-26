package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Standalone migration entry point used by Kubernetes pre-deploy Jobs. It runs only
 * Flyway for one Runtime owner database and exits without booting the Spring web/worker
 * application context. Runtime pods can disable startup migrations via
 * {@code ce.db.migration.enabled=false} once the migration Job owns schema rollout.
 */
public final class MigrationOnlyRunner {

    private MigrationOnlyRunner() {
    }

    public static boolean shouldRun() {
        return truthy(System.getenv("CE_DB_MIGRATION_ONLY"))
            || truthy(System.getProperty("ce.db.migration.only", "false"));
    }

    public static MigrateResult run(String owner) {
        String url = firstNonBlank(
            System.getenv("SPRING_DATASOURCE_URL"),
            System.getProperty("spring.datasource.url"));
        if (url == null) {
            throw new IllegalStateException(
                "CE_DB_MIGRATION_ONLY requires SPRING_DATASOURCE_URL for runtime owner " + owner);
        }
        String username = firstNonBlank(
            System.getenv("SPRING_DATASOURCE_USERNAME"),
            System.getProperty("spring.datasource.username"));
        String password = firstNonBlank(
            System.getenv("SPRING_DATASOURCE_PASSWORD"),
            System.getProperty("spring.datasource.password"));
        String driver = firstNonBlank(
            System.getenv("SPRING_DATASOURCE_DRIVER_CLASS_NAME"),
            System.getProperty("spring.datasource.driver-class-name"));

        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setUrl(url);
        if (username != null) dataSource.setUsername(username);
        if (password != null) dataSource.setPassword(password);
        if (driver != null) dataSource.setDriverClassName(driver);

        Flyway flyway = new ApplicationMigrationComposer().prepare(owner, dataSource);
        MigrateResult result = flyway.migrate();
        System.out.println("[migration] owner=" + owner
            + " executed=" + result.migrationsExecuted
            + " target=" + result.targetSchemaVersion
            + " success=" + result.success);
        return result;
    }

    private static boolean truthy(String value) {
        return value != null && ("true".equalsIgnoreCase(value.trim()) || "1".equals(value.trim()));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
