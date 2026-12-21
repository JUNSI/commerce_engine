package com.deepcommerce.admindomain;

import com.deepcommerce.common.persistence.flyway.StandaloneAdminMigrations;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.stereotype.Component;

@Component
public final class AdminDomainMigrationGuard implements FlywayMigrationStrategy {
    @Override
    public void migrate(Flyway flyway) {
        StandaloneAdminMigrations.migrateDomain(flyway);
    }
}
