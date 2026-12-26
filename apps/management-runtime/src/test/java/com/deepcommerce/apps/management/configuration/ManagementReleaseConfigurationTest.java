package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.application.release.JdbcReleaseAuthority;
import com.deepcommerce.configuration.application.release.JdbcReleaseAuthority.WorkloadIdentity;
import com.deepcommerce.configuration.application.release.ReleaseActivationService;
import com.deepcommerce.configuration.application.release.ReleaseAuthorization;
import com.deepcommerce.configuration.application.service.ApprovalPublicationCheck;
import com.deepcommerce.configuration.application.service.ReviewBaseline;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ManagementReleaseConfigurationTest {
    private static final String API = "spring.profiles.active=management-api";
    private static final String[] FLAGS = {"ce.configuration-drafts.http.enabled=true",
            "ce.configuration-drafts.approvals.enabled=true", "ce.management.release.enabled=true"};
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagementReleaseConfiguration.class);

    @Test void onlyExplicitPureApiCanRegisterTheReleasePath() {
        for (String profile : new String[]{"management-worker", "management-api,management-worker", "default"}) {
            runner.withPropertyValues(FLAGS).withPropertyValues("spring.profiles.active=" + profile)
                    .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReleaseActivationService.class)
                            .doesNotHaveBean(JdbcReleaseAuthority.class));
        }
        for (int i = 0; i < FLAGS.length; i++) {
            runner.withPropertyValues(API, FLAGS[(i + 1) % 3], FLAGS[(i + 2) % 3])
                    .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReviewBaseline.class)
                            .doesNotHaveBean(JdbcReleaseAuthority.class));
        }
    }

    private ApplicationContextRunner enabled() {
        return runner.withPropertyValues(API).withPropertyValues(FLAGS)
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));
    }

    @Test void missingTrustSourcesStopStartup() {
        var publishers = enabled().withBean(ReleaseAuthorization.class, () -> mock(ReleaseAuthorization.class));
        var workloads = publishers.withBean(WorkloadIdentity.class, () -> Optional::empty);
        for (var partial : new ApplicationContextRunner[]{enabled(), publishers, workloads}) {
            partial.run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseMessage("Exactly one Management release dependency is required"));
        }
    }

    private ApplicationContextRunner complete() {
        return enabled().withBean(ReleaseAuthorization.class, () -> mock(ReleaseAuthorization.class))
                .withBean(WorkloadIdentity.class, () -> Optional::empty)
                .withBean(ApprovalPublicationCheck.class, () -> mock(ApprovalPublicationCheck.class));
    }

    @Test void primaryCannotHideAnotherTrustSource() {
        for (var ambiguous : new ApplicationContextRunner[]{
                complete().withBean("otherPublisher", ReleaseAuthorization.class,
                        () -> mock(ReleaseAuthorization.class), bean -> bean.setPrimary(true)),
                complete().withBean("otherTransport", WorkloadIdentity.class,
                        () -> Optional::empty, bean -> bean.setPrimary(true)),
                complete().withBean("otherApproval", ApprovalPublicationCheck.class,
                        () -> mock(ApprovalPublicationCheck.class), bean -> bean.setPrimary(true))}) {
            ambiguous.run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseMessage("Exactly one Management release dependency is required"));
        }
    }

    @Test void reviewAndActivationShareTheSameService() {
        complete().run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(ReviewBaseline.class)
                    .hasSingleBean(JdbcReleaseAuthority.class);
            assertThat(context.getBean(ReviewBaseline.class)).isSameAs(context.getBean(ReleaseActivationService.class));
        });
    }
}
