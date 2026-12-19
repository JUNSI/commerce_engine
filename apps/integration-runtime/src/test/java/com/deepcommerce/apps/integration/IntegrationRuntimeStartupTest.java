package com.deepcommerce.apps.integration;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(classes = IntegrationRuntimeApplication.class)
@ActiveProfiles("integration-api")
@TestPropertySource(properties = {
    "spring.config.name=integration-runtime",
    "spring.datasource.url=jdbc:h2:mem:integration_api_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.rabbitmq.listener.simple.auto-startup=false",
    "spring.rabbitmq.listener.direct.auto-startup=false",
    "spring.cloud.consul.enabled=false",
    "spring.cloud.consul.discovery.enabled=false"
})
class IntegrationRuntimeApiStartupTest {

    @MockBean(name = "integrationTopology")
    private RabbitAdmin integrationTopology;

    @Test
    void contextLoads() {
    }
}

@SpringBootTest(classes = IntegrationRuntimeApplication.class)
@ActiveProfiles("integration-worker")
@TestPropertySource(properties = {
    "spring.config.name=integration-runtime",
    "spring.datasource.url=jdbc:h2:mem:integration_worker_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.rabbitmq.listener.simple.auto-startup=false",
    "spring.rabbitmq.listener.direct.auto-startup=false",
    "spring.cloud.consul.enabled=false",
    "spring.cloud.consul.discovery.enabled=false"
})
class IntegrationRuntimeWorkerStartupTest {

    @MockBean(name = "integrationTopology")
    private RabbitAdmin integrationTopology;

    @Test
    void contextLoads() {
    }
}
