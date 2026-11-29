package com.deepcommerce.platform.messaging.config;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.MessageProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Disposable-broker regression; missing Docker is a failure, never a skip. */
@Testcontainers
class DlxTopologyRabbitTest {
    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");
    private String virtualHost;

    @BeforeEach
    void isolatedVirtualHost() throws Exception {
        virtualHost = "dlx-control-" + UUID.randomUUID();
        assertThat(rabbit.execInContainer("rabbitmqctl", "add_vhost", virtualHost).getExitCode()).isZero();
        assertThat(rabbit.execInContainer("rabbitmqctl", "set_permissions", "-p", virtualHost,
                rabbit.getAdminUsername(), ".*", ".*", ".*").getExitCode()).isZero();
    }

    @Test
    void confirmedDeadLettersReachGlobalQueueAndOnlyTheMatchingServiceQueue() throws Exception {
        try (var context = DlxTopologyContextTest.context(RabbitDlxTopology.class, RetryDlxTopology.class);
             var factory = springFactory();
             var connection = clientFactory().newConnection()) {
            declare(context, factory);
            var expectedGlobal = new ArrayList<String>();
            var expectedService = new ArrayList<String>();
            try (var channel = connection.createChannel()) {
                channel.confirmSelect();
                for (int number = 0; number < 12; number++) {
                    var payload = "dead-letter-control-" + number;
                    expectedGlobal.add(payload);
                    boolean service = number % 2 == 0;
                    if (service) expectedService.add(payload);
                    channel.basicPublish("domain.events.dlx", service ? "dlx.topology-control" : "other.service.failed",
                            true, MessageProperties.PERSISTENT_BASIC, bytes(payload));
                }
                channel.waitForConfirmsOrDie(10_000);
            }
            // Verify after publisher channel closure, not just publisher success.
            try (var channel = connection.createChannel()) {
                assertThat(drain(channel, "dlq.domain.events")).containsExactlyElementsOf(expectedGlobal);
                assertThat(drain(channel, "dlx.topology-control")).containsExactlyElementsOf(expectedService);
            }
        }
    }

    @Test
    void unchangedFiveSecondRetryTtlReentersDomainExchangeOnItsOriginalRoutingKey() throws Exception {
        try (var context = DlxTopologyContextTest.context(RabbitDlxTopology.class, RetryDlxTopology.class);
             var factory = springFactory();
             var connection = clientFactory().newConnection();
             var channel = connection.createChannel()) {
            declare(context, factory);
            var correct = channel.queueDeclare("", false, true, true, null).getQueue();
            var incorrect = channel.queueDeclare("", false, true, true, null).getQueue();
            channel.queueBind(correct, "domain.events", "topology-control.retry.1");
            channel.queueBind(incorrect, "domain.events", "topology-control.retry.2");
            var payload = bytes("retry-expiration-control");
            channel.confirmSelect();
            channel.basicPublish("", "retry.topology-control.1", true, MessageProperties.PERSISTENT_BASIC, payload);
            channel.waitForConfirmsOrDie(10_000);
            assertThat(channel.basicGet(correct, false)).isNull();
            GetResponse response = null;
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (response == null && System.nanoTime() < deadline) {
                Thread.sleep(100);
                response = channel.basicGet(correct, false);
            }
            assertThat(response).as("Real queue TTL must dead-letter to the original domain routing key").isNotNull();
            assertThat(response.getBody()).isEqualTo(payload);
            channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
            assertThat(channel.basicGet(correct, true)).isNull();
            assertThat(channel.basicGet(incorrect, true)).isNull();
            assertThat(channel.basicGet("retry.topology-control.1", true)).isNull();
        }
    }

    @Test
    void incompatibleExistingDirectExchangeFailsDeclarationAndPreservesItsMessages() throws Exception {
        try (var context = DlxTopologyContextTest.context(RabbitDlxTopology.class, RetryDlxTopology.class);
             var factory = springFactory();
             var connection = clientFactory().newConnection()) {
            try (var channel = connection.createChannel()) {
                channel.exchangeDeclare("domain.events.dlx", "direct", true);
                channel.queueDeclare("legacy.retained.control", true, false, false, null);
                channel.queueBind("legacy.retained.control", "domain.events.dlx", "legacy.key");
                channel.confirmSelect();
                channel.basicPublish("domain.events.dlx", "legacy.key", true, MessageProperties.PERSISTENT_BASIC, bytes("before-incompatible-declaration"));
                channel.waitForConfirmsOrDie(10_000);
            }
            assertThatThrownBy(() -> declare(context, factory)).isInstanceOf(AmqpException.class)
                    .hasStackTraceContaining("PRECONDITION_FAILED").hasStackTraceContaining("inequivalent arg 'type'");
            try (var channel = connection.createChannel()) {
                // A topic migration must not replace the old exchange or its queues.
                channel.exchangeDeclare("domain.events.dlx", "direct", true);
                channel.confirmSelect();
                channel.basicPublish("domain.events.dlx", "legacy.key", true, MessageProperties.PERSISTENT_BASIC, bytes("after-incompatible-declaration"));
                channel.waitForConfirmsOrDie(10_000);
                assertThat(drain(channel, "legacy.retained.control")).containsExactly(
                        "before-incompatible-declaration", "after-incompatible-declaration");
            }
        }
        // Only the disposable container is removed by Testcontainers; application
        // code never deletes/recreates an existing exchange, queue or message.
    }

    private void declare(org.springframework.context.ApplicationContext context, CachingConnectionFactory factory) {
        var admin = new RabbitAdmin(factory);
        admin.setApplicationContext(context);
        admin.initialize(); // Default declaration exceptions remain fail-fast.
    }

    private ConnectionFactory clientFactory() {
        var factory = new ConnectionFactory();
        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());
        factory.setVirtualHost(virtualHost);
        factory.setAutomaticRecoveryEnabled(false);
        return factory;
    }

    private TestConnectionFactory springFactory() {
        return new TestConnectionFactory(clientFactory());
    }

    private static class TestConnectionFactory extends CachingConnectionFactory implements AutoCloseable {
        TestConnectionFactory(ConnectionFactory factory) {
            super(factory);
        }

        @Override
        public void close() {
            destroy();
        }
    }

    private static List<String> drain(Channel channel, String queue) throws Exception {
        var values = new ArrayList<String>();
        GetResponse message;
        while ((message = channel.basicGet(queue, false)) != null) {
            values.add(new String(message.getBody(), StandardCharsets.UTF_8));
            channel.basicAck(message.getEnvelope().getDeliveryTag(), false);
        }
        return values;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
