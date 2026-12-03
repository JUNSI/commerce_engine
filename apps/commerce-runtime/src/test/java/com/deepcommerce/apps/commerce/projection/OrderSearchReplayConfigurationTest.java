package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderSearchReplayConfigurationTest {
    private static final String ENABLED = "ce.order-search.replay.enabled=true";
    private static final String ISSUER = "https://recovery.example.invalid";

    @Test
    void requiresAnExplicitApiOptIn() {
        role("commerce-api").withPropertyValues(grant(0, ISSUER))
                .run(context -> assertThat(context).doesNotHaveBean(OrderSearchReplayAuthority.class));
        role("commerce-worker").withPropertyValues(ENABLED).withPropertyValues(grant(0, ISSUER))
                .run(context -> assertThat(context).doesNotHaveBean(OrderSearchReplayAuthority.class));
        role("commerce-api").withPropertyValues(ENABLED).withPropertyValues(grant(0, ISSUER))
                .run(context -> {
                    assertThat(context).hasSingleBean(OrderSearchReplayAuthority.class);
                    assertThat(context.getBean(OrderSearchReplayAuthority.class).allows(null, null)).isFalse();
                });
    }

    @Test
    void rejectsMissingAndDuplicateGrantsWhenEnabled() {
        role("commerce-api").withPropertyValues(ENABLED)
                .run(OrderSearchReplayConfigurationTest::assertReplayUnavailable);
        role("commerce-api").withPropertyValues(ENABLED).withPropertyValues(grant(0, ISSUER)).withPropertyValues(grant(1, ISSUER))
                .run(OrderSearchReplayConfigurationTest::assertReplayUnavailable);
        role("commerce-api").withPropertyValues(ENABLED).withPropertyValues(grant(1, ISSUER))
                .run(OrderSearchReplayConfigurationTest::assertReplayUnavailable);
    }

    @Test
    void rejectsInsecureIssuerAndIncompleteScopeWhenEnabled() {
        role("commerce-api").withPropertyValues(ENABLED).withPropertyValues(grant(0, "http://127.0.0.1"))
                .run(OrderSearchReplayConfigurationTest::assertReplayUnavailable);
        role("commerce-api").withPropertyValues(ENABLED).withPropertyValues(grant(0, ISSUER))
                .withPropertyValues("ce.order-search.replay.grants[0].seller=")
                .run(OrderSearchReplayConfigurationTest::assertReplayUnavailable);
    }

    private static void assertReplayUnavailable(AssertableApplicationContext context) {
        assertThat(context).hasNotFailed();
        assertThatThrownBy(() -> context.getBean(OrderSearchReplayAuthority.class).allows(null, null))
                .isInstanceOfSatisfying(DcException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                    assertThat(failure.isRetryable()).isTrue();
                });
    }

    private static ApplicationContextRunner role(String role) {
        return new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(role))
                .withUserConfiguration(OrderSearchReplayConfiguration.class);
    }

    private static String[] grant(int index, String issuer) {
        String prefix = "ce.order-search.replay.grants[" + index + "].";
        return new String[]{prefix + "issuer=" + issuer, prefix + "audience=ce-recovery", prefix + "subject=service-fixture",
                prefix + "tenant=tenant-fixture", prefix + "maison=maison-fixture", prefix + "market=market-fixture",
                prefix + "seller=seller-fixture"};
    }
}
