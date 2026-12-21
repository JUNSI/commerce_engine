package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.application.CrmMockWiringRunner;
import com.deepcommerce.adminbff.application.DataSeeder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class DemoProfileIsolationTest {
    @ParameterizedTest
    @CsvSource({"local,false", "prod,true", "production,true", "'local,prod',true", "'local,production',true"})
    void samplesAndEndpointRewritesRequireExplicitLocalOptIn(String profiles, boolean enabled) {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles.split(",")))
                .withPropertyValues("ce.admin.local-demo.enabled=" + enabled)
                .withUserConfiguration(DataSeeder.class, CrmMockWiringRunner.class)
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean(DataSeeder.class).doesNotHaveBean(CrmMockWiringRunner.class));
    }
}
