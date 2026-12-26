package com.deepcommerce.retaildocument;

import com.deepcommerce.common.persistence.flyway.StandaloneDocumentUpgrade;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.stereotype.Component;

@Component
public final class RetailDocumentMigrationGuard implements FlywayMigrationStrategy {
    @Override
    public void migrate(Flyway flyway) {
        StandaloneDocumentUpgrade.migrate(flyway, "retail-documents");
    }
}
