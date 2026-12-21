package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommerceRoleSettingsTest {
    private static MockEnvironment settings(String profile, String webType) {
        var environment = new MockEnvironment()
                .withProperty("spring.main.web-application-type", webType)
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.sql.init.mode", "never");
        environment.setActiveProfiles(profile, "metrics");
        return environment;
    }

    private static void check(MockEnvironment environment) {
        CommerceRuntimeApplication.guardCommerceRuntimeSettings(environment)
                .postProcessBeanFactory(new DefaultListableBeanFactory());
    }

    @ParameterizedTest
    @CsvSource({"commerce-api,servlet,commerce-worker", "commerce-worker,none,commerce-api"})
    void explicitRoleCannotBeReversedByActiveProfiles(String profile, String webType, String requested) {
        var environment = settings(profile, webType).withProperty("CE_COMMERCE_ROLE", requested);
        assertThatThrownBy(() -> check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CE_COMMERCE_ROLE").hasMessageContaining(profile);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "metrics", "commerce-api,commerce-worker"})
    void profileOverrideCannotMaskAnInvalidRole(String requested) {
        var environment = settings("commerce-api", "servlet").withProperty("CE_COMMERCE_ROLE", requested);
        assertThatThrownBy(() -> check(environment)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("requires exactly one role");
    }

    @ParameterizedTest
    @CsvSource({"commerce-api,servlet", "commerce-worker,none"})
    void permitsProfileOnlyAndMatchingRoleAlongsideUnrelatedProfiles(String role, String webType) {
        var environment = settings(role, webType);
        assertThatCode(() -> check(environment)).doesNotThrowAnyException();
        environment.setProperty("CE_COMMERCE_ROLE", role);
        assertThatCode(() -> check(environment)).doesNotThrowAnyException();
    }

    @Test
    void apiMustRemainServletEvenWithMatchingRole() {
        var environment = settings("commerce-api", "none").withProperty("CE_COMMERCE_ROLE", "commerce-api");
        assertThatThrownBy(() -> check(environment))
                .hasMessageContaining("commerce-api requires spring.main.web-application-type=servlet");
    }

    @ParameterizedTest
    @CsvSource({"spring.jpa.hibernate.ddl-auto,update", "spring.sql.init.mode,always",
            "spring.flyway.baseline-on-migrate,true", "spring.jpa.properties.hibernate.default_schema,other"})
    void matchingWorkerRoleCannotBypassMigrationSettings(String property, String value) {
        var environment = settings("commerce-worker", "none").withProperty("CE_COMMERCE_ROLE", "commerce-worker")
                .withProperty(property, value);
        assertThatThrownBy(() -> check(environment)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(property);
    }

    @Test
    void explicitSpringProfileCannotStartWorkerWithApiRole() {
        assertThatThrownBy(() -> {
            try (var ignored = CommerceRuntimeApplication.application().run(
                    "--CE_COMMERCE_ROLE=commerce-api",
                    "--spring.profiles.active=commerce-worker",
                    "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database")) {
                throw new AssertionError("Conflicting Commerce roles must prevent startup");
            }
        }).hasStackTraceContaining("CE_COMMERCE_ROLE commerce-api conflicts with active profile commerce-worker");
    }
}
