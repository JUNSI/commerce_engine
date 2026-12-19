package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class DraftExposureTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ConfigurationDraftPersistence.class,
                    ManagementConfigurationDrafts.class, ManagementConfigurationDraftEndpoint.class, ManagementApprovalEndpoint.class);

    @Test
    void draftRoutesAndOwnershipPersistenceAreOffByDefault() {
        assertHidden("spring.profiles.active=management-api");
    }

    @Test
    void workerCannotExposeDraftsEvenWhenSwitchIsOn() {
        assertHidden("spring.profiles.active=management-worker", "ce.configuration-drafts.http.enabled=true",
                "ce.configuration-drafts.approvals.enabled=true");
    }

    @Test
    void mixedRolesCannotRegisterDraftsOrApprovals() {
        assertHidden("spring.profiles.active=management-api,management-worker",
                "ce.configuration-drafts.http.enabled=true", "ce.configuration-drafts.approvals.enabled=true");
    }

    @Test
    void approvalsRequireBothSwitches() {
        for (String feature : new String[]{"http", "approvals"}) {
            new ApplicationContextRunner().withUserConfiguration(ManagementApprovalEndpoint.class)
                    .withPropertyValues("spring.profiles.active=management-api",
                            "ce.configuration-drafts." + feature + ".enabled=true")
                    .run(context -> assertThat(context).hasNotFailed()
                            .doesNotHaveBean(ManagementApprovalEndpoint.class)
                            .doesNotHaveBean(ManagementApprovalAuthority.class));
        }
    }

    private void assertHidden(String... properties) {
        runner.withPropertyValues(properties).run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(ConfigurationDraftPersistence.class)
                .doesNotHaveBean(ConfigEntryOwnershipRepository.class)
                .doesNotHaveBean(ManagementConfigurationDrafts.class)
                .doesNotHaveBean(ManagementConfigurationDraftEndpoint.class)
                .doesNotHaveBean(ManagementApprovalEndpoint.class)
                .doesNotHaveBean(ManagementApprovalAuthority.class));
    }
}
