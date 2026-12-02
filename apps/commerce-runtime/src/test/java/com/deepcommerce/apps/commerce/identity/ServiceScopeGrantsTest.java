package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceScopeGrantsTest {
    private static final String PREFIX = "ce.order-export.metadata";

    @Test
    void missingOrMalformedGrantsAreUnavailable() {
        assertUnavailable(new MockEnvironment());
        assertUnavailable(grant(new MockEnvironment(), 1));
        assertUnavailable(grant(new MockEnvironment(), 0).withProperty(PREFIX + ".grants[0].seller", ""));
        assertUnavailable(grant(new MockEnvironment(), 0)
                .withProperty(PREFIX + ".grants[0].issuer", "http://fixture.example.invalid"));
    }

    @Test
    void duplicateGrantsInvalidateTheCapabilityAndAValidTableRejectsMissingIdentity() {
        var environment = grant(new MockEnvironment(), 0);
        assertThat(ServiceScopeGrants.load(environment, PREFIX).allows(null, null)).isFalse();
        assertUnavailable(grant(environment, 1));
    }

    private static void assertUnavailable(MockEnvironment environment) {
        assertThatThrownBy(() -> ServiceScopeGrants.load(environment, PREFIX).allows(null, null))
                .isInstanceOfSatisfying(DcException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                    assertThat(failure.isRetryable()).isTrue();
                });
    }

    private static MockEnvironment grant(MockEnvironment environment, int index) {
        String key = PREFIX + ".grants[" + index + "].";
        return environment.withProperty(key + "issuer", "https://fixture.example.invalid")
                .withProperty(key + "audience", "exports").withProperty(key + "subject", "fixture-service")
                .withProperty(key + "tenant", "tenant").withProperty(key + "maison", "maison")
                .withProperty(key + "market", "market").withProperty(key + "seller", "seller");
    }
}
