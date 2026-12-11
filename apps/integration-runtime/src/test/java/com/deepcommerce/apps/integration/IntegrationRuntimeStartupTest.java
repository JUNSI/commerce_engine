package com.deepcommerce.apps.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = IntegrationRuntimeApplication.class)
@ActiveProfiles("integration-api")
class IntegrationRuntimeApiStartupTest {
    @Test
    void contextLoads() { }
}

@SpringBootTest(classes = IntegrationRuntimeApplication.class)
@ActiveProfiles("integration-worker")
class IntegrationRuntimeWorkerStartupTest {
    @Test
    void contextLoads() { }
}
