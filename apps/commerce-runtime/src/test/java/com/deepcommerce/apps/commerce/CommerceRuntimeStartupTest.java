package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
class CommerceRuntimeStartupTest {

    @Test
    void contextLoads() {
        // Verifies that CommerceRuntimeApplication can start with all domain modules
    }
}
