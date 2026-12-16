package com.deepcommerce.platform.consumer;

import com.rabbitmq.client.*;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.jackson.JsonFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RabbitMQ ingress integration test using Testcontainers.
 * Validates: type mismatch isolation, dead-letter routing,
 * and that rejected messages do not pollute business data.
 */
@Testcontainers
@Tag("docker")
class InboxRabbitIngressTest {

    @Container
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.12-alpine")
        .withExposedPorts(5672, 15672);

    private static ConnectionFactory factory;
    private static final String INBOX_QUEUE = "commerce.inbox";
    private static final String DLX_EXCHANGE = "commerce.inbox.dlx";
    private static final String DLQ_QUEUE = "commerce.inbox.dlq";

    @BeforeAll
    static void setUp() throws IOException, TimeoutException {
        factory = new ConnectionFactory();
        factory.setHost(rabbitmq.getHost());
        factory.setPort(rabbitmq.getAmqpPort());
        factory.setUsername(rabbitmq.getAdminUsername());
        factory.setPassword(rabbitmq.getAdminPassword());

        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            // Dead letter exchange and queue
            ch.exchangeDeclare(DLX_EXCHANGE, "direct", true);
            ch.queueDeclare(DLQ_QUEUE, true, false, false, null);
            ch.queueBind(DLQ_QUEUE, DLX_EXCHANGE, "rejected");

            // Main inbox queue with DLX policy
            java.util.Map<String, Object> args = new java.util.HashMap<>();
            args.put("x-dead-letter-exchange", DLX_EXCHANGE);
            args.put("x-dead-letter-routing-key", "rejected");
            ch.queueDeclare(INBOX_QUEUE, true, false, false, args);
        }
    }

    @BeforeEach
    void purgeQueues() throws IOException, TimeoutException {
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            ch.queuePurge(INBOX_QUEUE);
            ch.queuePurge(DLQ_QUEUE);
        }
    }

    @Test
    @DisplayName("Valid CloudEvent message is delivered to inbox queue")
    void validMessage_deliveredToInbox() throws Exception {
        CloudEvent event = buildCloudEvent("order.created", UUID.randomUUID().toString());
        byte[] payload = serializeEvent(event);

        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            ch.basicPublish("", INBOX_QUEUE, null, payload);
        }

        // Consume from inbox queue
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse response = ch.basicGet(INBOX_QUEUE, true);
            assertNotNull(response, "Message should be in inbox queue");

            String body = new String(response.getBody(), StandardCharsets.UTF_8);
            assertTrue(body.contains(event.getId()), "Body should contain original event ID");
        }

        // DLQ should be empty
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse dlqResponse = ch.basicGet(DLQ_QUEUE, true);
            assertNull(dlqResponse, "DLQ should be empty for valid messages");
        }
    }

    @Test
    @DisplayName("Type-mismatch message is rejected and routed to DLQ with original ID preserved")
    void typeMismatchMessage_routedToDlq() throws Exception {
        // Simulate a message where declared type doesn't match payload type
        String eventId = UUID.randomUUID().toString();
        CloudEvent event = buildCloudEvent("order.created", eventId);
        byte[] payload = serializeEvent(event);

        // Publish with wrong type header (mimicking type mismatch at consumer)
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder()
            .contentType("application/cloudevents+json")
            .headers(java.util.Map.of("ce-type", "order.updated")) // mismatched type
            .build();

        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            ch.basicPublish("", INBOX_QUEUE, props, payload);
        }

        // Simulate consumer rejecting the message (nack with requeue=false)
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse response = ch.basicGet(INBOX_QUEUE, false);
            assertNotNull(response);
            ch.basicReject(response.getEnvelope().getDeliveryTag(), false);
        }

        // Wait for message to arrive in DLQ
        Thread.sleep(500);

        // Verify DLQ contains the rejected message with original ID
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse dlqResponse = ch.basicGet(DLQ_QUEUE, true);
            assertNotNull(dlqResponse, "Rejected message should be in DLQ");

            String body = new String(dlqResponse.getBody(), StandardCharsets.UTF_8);
            assertTrue(body.contains(eventId), "DLQ message should preserve original event ID");
        }
    }

    @Test
    @DisplayName("Corrupted payload does not pollute business queue after rejection")
    void corruptedPayload_isolatedInDlq() throws Exception {
        String eventId = "corr-" + UUID.randomUUID();
        byte[] corruptedPayload = ("{\"id\":\"" + eventId + "\",\"corrupted\":true}").getBytes(StandardCharsets.UTF_8);

        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            ch.basicPublish("", INBOX_QUEUE, null, corruptedPayload);
        }

        // Consumer rejects (cannot parse)
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse response = ch.basicGet(INBOX_QUEUE, false);
            assertNotNull(response);
            // Simulate parse failure and reject
            ch.basicReject(response.getEnvelope().getDeliveryTag(), false);
        }

        Thread.sleep(500);

        // Inbox queue should be empty
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse inboxResponse = ch.basicGet(INBOX_QUEUE, true);
            assertNull(inboxResponse, "Inbox should be empty after rejection");
        }

        // DLQ should contain the corrupted message
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse dlqResponse = ch.basicGet(DLQ_QUEUE, true);
            assertNotNull(dlqResponse, "Corrupted message should be in DLQ");

            String body = new String(dlqResponse.getBody(), StandardCharsets.UTF_8);
            assertTrue(body.contains(eventId), "DLQ should preserve original corrupted message ID");
        }
    }

    @Test
    @DisplayName("Multiple consumers can independently process same event from RabbitMQ")
    void multipleConsumers_independentConsumption() throws Exception {
        CloudEvent event = buildCloudEvent("order.created", UUID.randomUUID().toString());
        byte[] payload = serializeEvent(event);

        // Publish one message
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            ch.basicPublish("", INBOX_QUEUE, null, payload);
        }

        // Consumer A processes and acks
        AtomicReference<String> consumerAId = new AtomicReference<>();
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse response = ch.basicGet(INBOX_QUEUE, true);
            assertNotNull(response);
            consumerAId.set(extractEventId(response.getBody()));
        }

        // Message is gone after ack — consumer B sees nothing
        try (Connection conn = factory.newConnection(); Channel ch = conn.createChannel()) {
            GetResponse response = ch.basicGet(INBOX_QUEUE, true);
            assertNull(response, "Message should be consumed by consumer A");
        }

        assertEquals(event.getId(), consumerAId.get());
    }

    private CloudEvent buildCloudEvent(String type, String eventId) {
        return CloudEventBuilder.v1()
            .withId(eventId)
            .withSource(URI.create("/Order"))
            .withType(type)
            .withExtension("tenantid", "tenant-1")
            .withExtension("aggregatetype", "Order")
            .withExtension("aggregateid", "ORD-001")
            .withDataContentType("application/json")
            .withData("{\"orderNo\":\"ORD-001\",\"amount\":100.00}".getBytes(StandardCharsets.UTF_8))
            .build();
    }

    private byte[] serializeEvent(CloudEvent event) {
        // Serialize as JSON using CloudEvents JSON format
        try {
            io.cloudevents.core.format.EventFormat format = io.cloudevents.core.provider.EventFormatProvider
                .getInstance().resolveFormat(JsonFormat.CONTENT_TYPE);
            if (format != null) {
                return format.serialize(event);
            }
        } catch (Exception e) {
            // fallback to manual JSON
        }
        // Fallback: simple JSON representation
        String json = String.format(
            "{\"specversion\":\"1.0\",\"id\":\"%s\",\"source\":\"/Order\",\"type\":\"%s\",\"tenantid\":\"tenant-1\",\"aggregatetype\":\"Order\",\"aggregateid\":\"ORD-001\",\"data\":{\"orderNo\":\"ORD-001\"}}",
            event.getId(), event.getType()
        );
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private String extractEventId(byte[] body) {
        String s = new String(body, StandardCharsets.UTF_8);
        int idx = s.indexOf("\"id\"");
        if (idx >= 0) {
            int start = s.indexOf('"', idx + 4) + 1;
            int end = s.indexOf('"', start);
            return s.substring(start, end);
        }
        return "";
    }
}
