package com.deepcommerce.platform;

import com.rabbitmq.client.ConnectionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Explicit disposable-infrastructure gate, independent of application fixtures.
 * Automatically executed by Failsafe during verify; never skip for missing Docker.
 * Scoped Surefire invocation with -Dtest=LocalInfrastructureIT is also supported.
 */
@SpringBootTest(classes = LocalInfrastructureIT.TestApplication.class)
class LocalInfrastructureIT extends AbstractIntegrationTest {
    // Exercise the shared dynamic-property fixture without loading a business app.
    @SpringBootConfiguration(proxyBeanMethods = false)
    static class TestApplication { }

    @Autowired
    private Environment environment;

    @Test
    void mysqlCommitsAndRollsBackOverPublishedPort() throws Exception {
        assertEquals(mysql.getJdbcUrl(), environment.getProperty("spring.datasource.url"));
        assertEquals(mysql.getUsername(), environment.getProperty("spring.datasource.username"));
        assertEquals(mysql.getPassword(), environment.getProperty("spring.datasource.password"));
        try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             var sql = connection.createStatement()) {
            sql.executeUpdate("CREATE TABLE harness_transaction (id BIGINT PRIMARY KEY, value_text VARCHAR(32) NOT NULL)");
            sql.executeUpdate("INSERT INTO harness_transaction VALUES (1, 'committed')");
            connection.setAutoCommit(false);
            sql.executeUpdate("INSERT INTO harness_transaction VALUES (2, 'rolled_back')");
            connection.rollback();
        }
        try (var connection = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT id, value_text FROM harness_transaction ORDER BY id")) {
            assertTrue(rows.next());
            assertEquals(1, rows.getLong("id"));
            assertEquals("committed", rows.getString("value_text"));
            assertFalse(rows.next(), "The rolled-back row must not persist");
        }
    }

    @Test
    void rabbitConfirmsAndDeliversOverPublishedPort() throws Exception {
        var factory = new ConnectionFactory();
        assertEquals(rabbitmq.getHost(), environment.getProperty("spring.rabbitmq.host"));
        assertEquals(rabbitmq.getAmqpPort(), environment.getProperty("spring.rabbitmq.port", Integer.class));
        assertEquals(rabbitmq.getAdminUsername(), environment.getProperty("spring.rabbitmq.username"));
        assertEquals(rabbitmq.getAdminPassword(), environment.getProperty("spring.rabbitmq.password"));
        factory.setHost(environment.getRequiredProperty("spring.rabbitmq.host"));
        factory.setPort(environment.getRequiredProperty("spring.rabbitmq.port", Integer.class));
        factory.setUsername(environment.getRequiredProperty("spring.rabbitmq.username"));
        factory.setPassword(environment.getRequiredProperty("spring.rabbitmq.password"));
        factory.setConnectionTimeout(10_000);
        try (var connection = factory.newConnection()) {
            String queue;
            try (var channel = connection.createChannel()) {
                // Keep the exclusive queue until the connection closes, so closing
                // this channel requeues any message whose acknowledgment was lost.
                queue = channel.queueDeclare("", false, true, false, null).getQueue();
                var payload = "ce-infrastructure-confirm".getBytes(StandardCharsets.UTF_8);
                channel.confirmSelect();
                channel.basicPublish("", queue, true, null, payload);
                channel.waitForConfirmsOrDie(10_000);
                var delivered = channel.basicGet(queue, false);
                assertNotNull(delivered, "Confirmed publication must reach the declared queue");
                assertArrayEquals(payload, delivered.getBody());
                channel.basicAck(delivered.getEnvelope().getDeliveryTag(), false);
            }
            try (var channel = connection.createChannel()) {
                assertNull(channel.basicGet(queue, true), "Acknowledged message must remain absent after channel closure");
            }
        }
    }
}
