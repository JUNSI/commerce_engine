package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommerceRuntimeRoleTest {

    @Test
    void refusesMissingAndConflictingRolesBeforeConnecting() {
        assertRejected("requires exactly one role", "--CE_COMMERCE_ROLE=");
        assertRejected("requires exactly one role", "--CE_COMMERCE_ROLE=commerce-api,commerce-worker");
    }

    @Test
    void refusesWebTypeOverridesBeforeConnecting() {
        assertRejected("profile commerce-worker requires spring.main.web-application-type=none",
                "--CE_COMMERCE_ROLE=commerce-worker", "--spring.main.web-application-type=servlet");
    }

    private void assertRejected(String message, String... roleSettings) {
        var args = Stream.concat(Stream.of("--server.port=0",
                        "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database"), Arrays.stream(roleSettings))
                .toArray(String[]::new);
        assertThatThrownBy(() -> {
            try (var ignored = CommerceRuntimeApplication.application().run(args)) {
                throw new AssertionError("Invalid Commerce role settings must prevent startup");
            }
        }).hasStackTraceContaining("Commerce runtime " + message);
    }
}
