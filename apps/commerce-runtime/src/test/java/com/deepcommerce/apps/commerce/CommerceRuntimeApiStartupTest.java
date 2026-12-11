package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
@TestPropertySource(properties = {
    "spring.main.web-application-type=servlet",
    "spring.datasource.url=jdbc:h2:mem:testdb",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.rabbitmq.listener.auto-startup=false"
})
class CommerceRuntimeApiStartupTest {

    @MockBean
    private FlywayMigrationInitializer commerceMigration;

    @MockBean(name = "commerceTopology")
    private RabbitAdmin commerceTopology;

    @Test
    void contextLoads() {
        // Verifies API profile starts correctly with servlet web application type
    }
}
