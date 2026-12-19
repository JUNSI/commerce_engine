package com.deepcommerce.common.persistence.flyway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationRuntimeSettingsTest {
    private MockEnvironment settings() {
        return new MockEnvironment().withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.sql.init.mode", "never");
    }

    @Test
    void effectiveValidationOnlyConfigurationIsAccepted() {
        assertDoesNotThrow(() -> ApplicationRuntimeSettings.validateSchema(settings(), "fixture"));
    }

    @Test
    void unspecifiedSchemaPolicyDoesNotPass() {
        assertThrows(IllegalStateException.class,
                () -> ApplicationRuntimeSettings.validateSchema(new MockEnvironment(), "fixture"));
    }

    @ParameterizedTest
    @CsvSource({
            "spring.jpa.hibernate.ddl-auto,update",
            "spring.jpa.hibernate.ddl-auto,create-drop",
            "spring.jpa.generate-ddl,true",
            "spring.sql.init.mode,always",
            "spring.flyway.baseline-on-migrate,true",
            "spring.main.allow-bean-definition-overriding,true",
            "spring.main.lazy-initialization,true",
            "spring.jpa.properties.hibernate.hbm2ddl.auto,create",
            "spring.jpa.properties.hibernate.default_schema,foreign",
            "spring.jpa.properties.hibernate.default_catalog,foreign",
            "spring.jpa.properties.jakarta.persistence.schema-generation.database.action,drop-and-create",
            "spring.jpa.properties.javax.persistence.schema-generation.scripts.action,create"
    })
    void rejectsSchemaControlOverrides(String key, String value) {
        var environment = settings().withProperty(key, value);
        var error = assertThrows(IllegalStateException.class,
                () -> ApplicationRuntimeSettings.validateSchema(environment, "fixture"));
        assertTrue(error.getMessage().contains(key));
    }
}
