package com.deepcommerce.configuration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class UconfigurationApplicationTests {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationContext context;

    @Test
    void contextLoads() {
        org.assertj.core.api.Assertions.assertThat(context.getBeansOfType(
                com.deepcommerce.platform.outbox.OutboxRelayPoller.class)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(context.getBeansOfType(
                org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
    }
}
