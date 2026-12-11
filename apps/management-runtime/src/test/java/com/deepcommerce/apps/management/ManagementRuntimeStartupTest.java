package com.deepcommerce.apps.management;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-api")
class ManagementRuntimeApiStartupTest {
    @Test
    void contextLoads() { }
}

@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-worker")
class ManagementRuntimeWorkerStartupTest {
    @Test
    void contextLoads() { }
}
