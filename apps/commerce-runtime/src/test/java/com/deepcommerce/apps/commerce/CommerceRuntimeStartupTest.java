package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
class CommerceRuntimeApiStartupTest {
    @Test
    void contextLoads() {
        // Verifies API profile starts correctly with servlet web application type
    }
}

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-worker")
class CommerceRuntimeWorkerStartupTest {
    @Test
    void contextLoads() {
        // Verifies Worker profile starts correctly with none web application type
    }
}
