package com.deepcommerce.adminbff;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class AdminBffApplicationTests {

    static {
        if (System.getProperty("ce.auth.config.key") == null) {
            System.setProperty("ce.auth.config.key", "admin-bff-test-config-key");
        }
    }

    @Test
    void contextLoads() {
    }
}
