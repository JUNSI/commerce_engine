package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FlywayConfig {

    @Bean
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
}
