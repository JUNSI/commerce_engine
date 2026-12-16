package com.deepcommerce.platform;

import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Supply the same environment keys used by the packaged applications. */
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class RuntimeInfrastructure {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    @Container
    protected static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-management-alpine");
    @Container
    static final GenericContainer<?> consul = new GenericContainer<>("hashicorp/consul:1.18.2")
            .withCommand("agent", "-dev", "-client=0.0.0.0").withExposedPorts(8500);

    protected static void configure(DynamicPropertyRegistry properties, String prefix) {
        properties.add(prefix + "_DB_URL", mysql::getJdbcUrl);
        properties.add(prefix + "_DB_USER", mysql::getUsername);
        properties.add(prefix + "_DB_PASSWORD", mysql::getPassword);
        properties.add(prefix + "_MQ_HOST", broker::getHost);
        properties.add(prefix + "_MQ_PORT", broker::getAmqpPort);
        properties.add(prefix + "_MQ_USER", broker::getAdminUsername);
        properties.add(prefix + "_MQ_PASSWORD", broker::getAdminPassword);
        properties.add("spring.cloud.consul.host", consul::getHost);
        properties.add("spring.cloud.consul.port", () -> consul.getMappedPort(8500));
    }
}
