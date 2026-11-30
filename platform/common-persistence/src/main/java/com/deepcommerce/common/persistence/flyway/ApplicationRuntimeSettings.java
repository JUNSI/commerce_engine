package com.deepcommerce.common.persistence.flyway;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import java.util.Map;

/** Validate the effective settings for a relational runtime before connecting or running schema SQL. */
public final class ApplicationRuntimeSettings {
    private ApplicationRuntimeSettings() {
    }

    public static void validate(Environment environment, String label, String configName, String owner) {
        requireSetting(environment, label, "spring.config.name", configName);
        requireSetting(environment, label, "spring.application.name", owner);
        requireSetting(environment, label, "spring.jpa.hibernate.ddl-auto", "validate");
        requireSetting(environment, label, "spring.sql.init.mode", "never");
        requireSetting(environment, label, "grpc.server.port", "-1");
        requireSetting(environment, label, "spring.jpa.generate-ddl", "false", "false");
        requireSetting(environment, label, "spring.main.allow-bean-definition-overriding", "false", "false");
        requireSetting(environment, label, "spring.main.lazy-initialization", "false", "false");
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
        if (environment.containsProperty("grpc.server.in-process-name")) {
            throw new IllegalStateException(label + " forbids setting grpc.server.in-process-name");
        }
    }

    public static void requireSetting(Environment environment, String label, String property, String expected) {
        requireSetting(environment, label, property, expected, "");
    }

    private static void requireSetting(Environment environment, String label, String property, String expected, String fallback) {
        if (!expected.equals(environment.getProperty(property, fallback))) {
            throw new IllegalStateException(label + " requires " + property + "=" + expected);
        }
    }
}
