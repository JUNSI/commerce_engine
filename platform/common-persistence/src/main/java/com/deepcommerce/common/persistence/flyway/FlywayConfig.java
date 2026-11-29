package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;

@Configuration
public class FlywayConfig {

    @Bean
    @ConditionalOnProperty(prefix = "ce.migrations", name = "enabled", havingValue = "false", matchIfMissing = true)
    public FlywayConfigurationCustomizer flywayConfigurationCustomizer(
            @Value("${spring.application.name:}") String serviceName) {
        return new FlywayConfigurationCustomizer() {
            @Override
            public void customize(FluentConfiguration configuration) {
                // 追加 service-specific location；Spring Boot 默认已扫描 classpath:db/migration
                if (serviceName != null && !serviceName.isBlank()) {
                    configuration.locations(
                            "classpath:db/migration",
                            "classpath:db/migration/" + serviceName
                    );
                }
            }
        };
    }

    /** Opt-in until every legacy domain has an independently verified adoption path. */
    @Bean
    @ConditionalOnProperty(prefix = "ce.migrations", name = "enabled", havingValue = "true")
    public FlywayConfigurationCustomizer canonicalFlywayConfigurationCustomizer(
            @Value("${ce.migrations.owner:}") String owner) {
        CanonicalMigrationManifest.requireOwner(owner);
        return configuration -> CanonicalMigrationManifest.configure(configuration, owner);
    }

    @Bean
    @ConditionalOnProperty(prefix = "ce.migrations", name = "enabled", havingValue = "true")
    public FlywayMigrationStrategy canonicalFlywayMigrationStrategy(
            @Value("${ce.migrations.owner:}") String owner) {
        return new CanonicalMigrationStrategy(owner);
    }
}
