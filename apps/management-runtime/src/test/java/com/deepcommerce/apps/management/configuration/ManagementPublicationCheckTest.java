package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.Publication;
import com.deepcommerce.configuration.application.service.ApprovalPublicationCheck;
import com.deepcommerce.configuration.application.service.ApprovalService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ManagementPublicationCheckTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagementPublicationCheck.class)
            .withPropertyValues("ce.configuration-drafts.http.enabled=true",
                    "ce.configuration-drafts.approvals.enabled=true");
    private static final String API = "spring.profiles.active=management-api";
    private static final String RELEASE = "ce.management.release.enabled=true";

    @Test void disabledOrWorkerDoesNotRegister() {
        for (var inactive : new ApplicationContextRunner[]{runner.withPropertyValues(API),
                runner.withPropertyValues(RELEASE, "spring.profiles.active=management-worker"),
                runner.withPropertyValues(RELEASE, "spring.profiles.active=management-api,management-worker")}) {
            inactive.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ApprovalPublicationCheck.class));
        }
    }

    @Test void requiresOneApprovalServiceEvenWithPrimary() {
        var enabled = runner.withPropertyValues(API, RELEASE);
        enabled.run(context -> assertThat(context).hasFailed()
                .getFailure().hasRootCauseMessage("One Management approval service is required"));
        enabled.withBean("first", ApprovalService.class, () -> mock(ApprovalService.class))
                .withBean("second", ApprovalService.class, () -> mock(ApprovalService.class), bean -> bean.setPrimary(true))
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseMessage("One Management approval service is required"));
    }

    @Test void exactCandidateAndDenialSurviveTheAdapter() {
        var approvals = mock(ApprovalService.class);
        var candidate = new Publication("publisher", "T", "M", 42, 3, "APR", "a".repeat(64),
                "b".repeat(64), "c".repeat(64));
        var denied = new IllegalStateException("denied");
        doThrow(denied).when(approvals).requirePublishable(eq("credential"), same(candidate));
        runner.withPropertyValues(API, RELEASE).withBean(ApprovalService.class, () -> approvals).run(context -> {
            var check = context.getBean(ApprovalPublicationCheck.class);
            assertThatThrownBy(() -> check.requirePublishable("credential", candidate)).isSameAs(denied);
            verify(approvals).requirePublishable(eq("credential"), same(candidate));
            verifyNoMoreInteractions(approvals);
        });
    }
}
