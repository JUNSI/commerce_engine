package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class DraftExposureTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ConfigurationDraftPersistence.class,
                    ManagementConfigurationDrafts.class, ManagementConfigurationDraftEndpoint.class);

    @Test
    void draftRoutesAndOwnershipPersistenceAreOffByDefault() {
        assertHidden("spring.profiles.active=management-api");
    }

    @Test
    void workerCannotExposeDraftsEvenWhenSwitchIsOn() {
        assertHidden("spring.profiles.active=management-worker", "ce.configuration-drafts.http.enabled=true");
    }

    private void assertHidden(String... properties) {
        runner.withPropertyValues(properties).run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(ConfigurationDraftPersistence.class)
                .doesNotHaveBean(ConfigEntryOwnershipRepository.class)
                .doesNotHaveBean(ManagementConfigurationDrafts.class)
                .doesNotHaveBean(ManagementConfigurationDraftEndpoint.class));
    }
}
