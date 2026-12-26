package com.deepcommerce.common.persistence.flyway;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import java.util.Map;

import lombok.Builder;
import lombok.Value;

/**
 * Runtime-specific settings for migration composition.
 */
@Value
@Builder
public class ApplicationRuntimeSettings {
    String applicationName;
    boolean skipLegacyCheck;
    boolean baselineOnMigrate;

    /** Keep schema changes exclusively in the application migration chain (adapted from fd5d7d9c). */
    public static void validateSchema(Environment environment, String label) {
        requireSetting(environment, label, "spring.jpa.hibernate.ddl-auto", "validate");
        requireSetting(environment, label, "spring.sql.init.mode", "never");
        requireSetting(environment, label, "spring.jpa.generate-ddl", "false", "false");
        requireSetting(environment, label, "spring.main.allow-bean-definition-overriding", "false", "false");
        requireSetting(environment, label, "spring.main.lazy-initialization", "false", "false");
        requireSetting(environment, label, "spring.flyway.baseline-on-migrate", "false", "false");
        var jpaOptions = Binder.get(environment)
                .bind("spring.jpa.properties", Bindable.mapOf(String.class, String.class))
                .orElse(Map.of());
        for (String property : new String[]{"hibernate.hbm2ddl.auto", "hibernate.default_catalog",
                "hibernate.default_schema", "jakarta.persistence.schema-generation.database.action",
                "jakarta.persistence.schema-generation.scripts.action",
                "javax.persistence.schema-generation.database.action",
                "javax.persistence.schema-generation.scripts.action"}) {
            if (jpaOptions.containsKey(property)) {
                throw new IllegalStateException(label + " forbids setting spring.jpa.properties." + property);
            }
        }
    }

    private static void requireSetting(Environment environment, String label, String property, String expected) {
        requireSetting(environment, label, property, expected, "");
    }

    private static void requireSetting(Environment environment, String label, String property, String expected, String fallback) {
        if (!expected.equals(environment.getProperty(property, fallback))) {
            throw new IllegalStateException(label + " requires " + property + "=" + expected);
        }
    }
}
