package com.deepcommerce.apps.payment;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = PaymentRuntimeApplication.class)
@ActiveProfiles("payment-api")
class PaymentRuntimeApiStartupTest {
    @Test
    void contextLoads() { }
}

@SpringBootTest(classes = PaymentRuntimeApplication.class)
@ActiveProfiles("payment-worker")
class PaymentRuntimeWorkerStartupTest {
    @Test
    void contextLoads() { }
}
