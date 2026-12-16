package com.deepcommerce.platform.consumer;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.platform.config.RabbitEventConfig;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.amqp.rabbit.support.DefaultMessagePropertiesConverter;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import static org.assertj.core.api.Assertions.*;

/** Actual MANUAL consumer + existing retry/DLX topology + canonical MySQL. No producer authorization is inferred. */
@Testcontainers
class InboxRabbitIngressTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29").withDatabaseName("inbox_broker_ingress");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-alpine");
    private static final String SERVICE = "inbox-ingress-fixture";
    private static final String TYPE = "fixture.inbox.v1";
    private static final String ROUTING = "fixture.ingress";
    static JdbcTemplate jdbc;
    static InboxProcessor inbox;
    static DataSourceTransactionManager transactions;
    CachingConnectionFactory factory;
    RabbitTemplate rabbit;
    RabbitAdmin admin;
    AnnotationConfigApplicationContext topology;
    SimpleMessageListenerContainer container;
    String virtualHost;
    String queue;
    final List<byte[]> deliveredBodies = new CopyOnWriteArrayList<>();
    final List<Long> deliveredTimes = new CopyOnWriteArrayList<>();
    final List<MessageProperties> deliveredProperties = new CopyOnWriteArrayList<>();
    final AtomicReference<Exception> asynchronousFailure = new AtomicReference<>();

    @BeforeAll static void database() {
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        new ApplicationMigrationComposer().prepare("commerce", ds).migrate();
        new JdbcTemplate(ds).execute("CREATE TABLE inbox_fixture_effects (id BIGINT PRIMARY KEY, "
                + "payment_no VARCHAR(64), amount DECIMAL(18,2), currency VARCHAR(3), status VARCHAR(16)) ENGINE=InnoDB");
        jdbc = new JdbcTemplate(ds);
        transactions = new DataSourceTransactionManager(ds);
        inbox = new InboxProcessor(ds, transactions);
    }

    @BeforeEach void setup() throws Exception {
        jdbc.update("DELETE FROM consumed_events");
        jdbc.update("DELETE FROM inbox_aggregate_versions");
        jdbc.update("DELETE FROM inbox_fixture_effects");
        jdbc.update("INSERT INTO inbox_fixture_effects(id,payment_no,amount,currency,status) VALUES(1,'SYNTHETIC-BROKER-EFFECT',0,'CNY','PENDING')");
        virtualHost = "inbox-ingress-" + UUID.randomUUID();
        assertThat(broker.execInContainer("rabbitmqctl", "add_vhost", virtualHost).getExitCode()).isZero();
        assertThat(broker.execInContainer("rabbitmqctl", "set_permissions", "-p", virtualHost,
                broker.getAdminUsername(), ".*", ".*", ".*").getExitCode()).isZero();
        factory = new CachingConnectionFactory(clientFactory());
        rabbit = new RabbitEventConfig().rabbitTemplate(factory, new RabbitEventConfig().jsonMessageConverter());
        topology = new AnnotationConfigApplicationContext();
        topology.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", Map.of("spring.application.name", SERVICE)));
        topology.register(RetryDlxTopology.class, RabbitDlxTopology.class);
        topology.refresh();
        admin = new RabbitAdmin(factory);
        admin.setApplicationContext(topology);
        admin.initialize();
        queue = "ingress." + UUID.randomUUID();
        admin.declareQueue(QueueBuilder.durable(queue).build());
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", ROUTING, null));
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", SERVICE + ".retry.*", null));
    }

    @AfterEach void cleanup() {
        if (container != null) container.stop();
        if (factory != null) factory.destroy();
        if (topology != null) topology.close();
        assertThat(asynchronousFailure.get()).as("Manual consumer must not silently fail").isNull();
    }

    @Test void transientFailureRollsBackThenExistingFiveSecondRetryKeepsOriginalStoredBodyAndId() throws Exception {
        var attempts = new AtomicInteger();
        var releaseRecovery = new CountDownLatch(1);
        start(listener(event -> {
            int attempt = attempts.incrementAndGet();
            if (attempt > 1 && !releaseRecovery.await(12, TimeUnit.SECONDS)) throw new IllegalStateException("fixture coordination timeout");
            jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1");
            if (attempt == 1) throw new TransientDataAccessResourceException("synthetic transient database operation");
        }));
        String eventId = "retry-" + UUID.randomUUID();
        var original = message(envelope(eventId), eventId);
        try {
            sendConfirmed(original);
            await(() -> ready("retry." + SERVICE + ".1") == 1 || attempts.get() > 1, 12);
            assertAmount("0.00");
            assertThat(consumed()).isZero();
            assertThat(ready("dlx." + SERVICE)).isZero();
        } finally { releaseRecovery.countDown(); }
        await(() -> consumed() == 1, 15);
        assertAmount("1.00");
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(deliveredBodies).hasSize(2).allSatisfy(body -> assertThat(body).isEqualTo(original.getBody()));
        assertThat(deliveredTimes.get(1) - deliveredTimes.get(0)).isGreaterThanOrEqualTo(Duration.ofMillis(4500).toNanos());
        assertThat(deliveredProperties.get(1).getHeaders().get(InboxRabbitListener.RETRY_HEADER)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT event_id FROM consumed_events", String.class)).isEqualTo(eventId);
        assertThat(deliveredProperties).allSatisfy(properties -> assertThat(properties.getMessageId()).isEqualTo(eventId));
        assertThat(jdbc.queryForObject("SELECT last_event_id FROM inbox_aggregate_versions", String.class)).isEqualTo(eventId);
        assertThat(ready("retry." + SERVICE + ".1")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "tenant", "type", "retry-header", "message-id", "foreign-tenant"})
    void malformedInputGoesToExistingDlqWithoutHandlerEffectOrAutomaticRetry(String invalid) throws Exception {
        var handled = new AtomicInteger();
        start(listener(event -> { handled.incrementAndGet(); jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1"); }));
        String id = "invalid-" + UUID.randomUUID();
        byte[] body = envelope(id);
        if (invalid.equals("json")) body = "{not-json".getBytes(StandardCharsets.UTF_8);
        else if (invalid.equals("tenant")) body = serialized(CloudEventBuilder.from(decoded(body)).withoutExtension("tenantid").build());
        else if (invalid.equals("foreign-tenant")) body = serialized(CloudEventBuilder.from(decoded(body))
                .withExtension("tenantid", "different-tenant").build());
        else if (invalid.equals("type")) body = serialized(CloudEventBuilder.from(decoded(body)).withType("unexpected.type").build());
        var original = message(body, invalid.equals("json") ? null : id);
        if (invalid.equals("message-id")) original.getMessageProperties().setMessageId("different-id");
        original.getMessageProperties().setExpiration("60000");
        if (invalid.equals("retry-header")) original.getMessageProperties().setHeader(InboxRabbitListener.RETRY_HEADER, "not-a-count");
        sendConfirmed(original);
        var rejected = rabbit.receive("dlx." + SERVICE, 10000);
        assertThat(rejected).isNotNull();
        assertThat(rejected.getBody()).isEqualTo(body);
        assertThat(rejected.getMessageProperties().getMessageId()).isEqualTo(original.getMessageProperties().getMessageId());
        assertThat(rejected.getMessageProperties().getHeaders().get(InboxRabbitListener.DISPOSITION_HEADER)).isEqualTo("invalid");
        assertThat(rejected.getMessageProperties().getHeaders().get("ce-inbox-original-expiration")).isEqualTo("60000");
        assertThat(handled.get()).isZero();
        assertThat(consumed()).isZero();
        assertAmount("0.00");
        for (int level=1;level<=3;level++) assertThat(ready("retry." + SERVICE + "." + level)).isZero();
    }

    @Test void unclassifiedBusinessFailureIsQuarantinedAndExplicitReplayPreservesIdAndDeduplicates() throws Exception {
        var repaired = new AtomicBoolean();
        var handled = new AtomicInteger();
        start(listener(event -> {
            handled.incrementAndGet();
            jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1");
            if (!repaired.get()) throw new IllegalArgumentException("synthetic unclassified business failure");
        }));
        String id = "replay-" + UUID.randomUUID();
        var original = message(envelope(id), id);
        sendConfirmed(original);
        await(() -> ready("dlx." + SERVICE) == 1, 10);
        assertAmount("0.00");
        assertThat(consumed()).isZero();
        repaired.set(true);
        // Explicit authorized fixture replay; no production replay/signing authority is claimed.
        // Keep DLQ delivery unacked until the unchanged body has been confirmed and routed back to ingress.
        try (var connection = clientFactory().newConnection(); var channel = connection.createChannel()) {
            var stored = channel.basicGet("dlx." + SERVICE, false);
            assertThat(stored).isNotNull();
            assertThat(stored.getBody()).isEqualTo(original.getBody());
            assertThat(stored.getProps().getHeaders().get(InboxRabbitListener.DISPOSITION_HEADER).toString()).isEqualTo("quarantine");
            assertThat(stored.getProps().getHeaders().get(InboxRabbitListener.FAILURE_HEADER).toString()).isEqualTo("unclassified-handler");
            var returned = new AtomicReference<com.rabbitmq.client.Return>();
            channel.addReturnListener((com.rabbitmq.client.ReturnCallback) returned::set);
            channel.confirmSelect();
            channel.basicPublish("domain.events", ROUTING, true, stored.getProps(), stored.getBody());
            channel.waitForConfirmsOrDie(10000);
            assertThat(returned.get()).isNull();
            channel.basicAck(stored.getEnvelope().getDeliveryTag(), false);
        }
        await(() -> consumed() == 1, 10);
        sendConfirmed(original);
        await(() -> deliveredBodies.size() >= 3, 10);
        assertAmount("1.00");
        assertThat(handled.get()).isEqualTo(2);
        assertThat(consumed()).isEqualTo(1);
        assertThat(deliveredBodies).allSatisfy(bytes -> assertThat(bytes).isEqualTo(original.getBody()));
        assertThat(jdbc.queryForObject("SELECT event_id FROM consumed_events", String.class)).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unroutableRetryHandoffRetainsSourceUntilRecoveryRatherThanAcknowledgingItAway(boolean conditionalRouting)
            throws Exception {
        admin.deleteQueue("retry." + SERVICE + ".1");
        String id = "retained-" + UUID.randomUUID();
        var original = message(envelope(id), id);
        var probe = new CorrelationData();
        rabbit.send("", "retry." + SERVICE + ".1", original, probe);
        assertThat(probe.getFuture().get(10, TimeUnit.SECONDS).isAck()).isTrue();
        assertThat(probe.getReturned()).isNotNull();
        if (conditionalRouting) {
            rabbit.setMandatoryExpressionString("messageProperties.headers['ce-inbox-disposition'] == null");
            assertThat(rabbit.isMandatoryFor(original)).isTrue();
        }
        sendConfirmed(original);
        try (var connection = clientFactory().newConnection(); var channel = connection.createChannel()) {
            var delivery = channel.basicGet(queue, false);
            listener(event -> {
                jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1");
                throw new TransientDataAccessResourceException("synthetic transient failure");
            }).onMessage(convert(delivery), channel);
            var retained = channel.basicGet(queue, false);
            assertThat(retained).isNotNull();
            assertThat(retained.getBody()).isEqualTo(original.getBody());
            assertThat(consumed()).isZero();
            assertAmount("0.00");
            listener(event -> jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1")).onMessage(convert(retained), channel);
        }
        assertAmount("1.00");
        assertThat(jdbc.queryForObject("SELECT event_id FROM consumed_events", String.class)).isEqualTo(id);
        assertThat(ready("dlx." + SERVICE)).isZero();
    }

    @Test void exhaustedExplicitTransientFailureGoesToDlqWithOriginalIdentityAndNoEffect() throws Exception {
        start(listener(event -> {
            jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1");
            throw new RetryableInboxException("explicit synthetic retryable condition");
        }));
        String id = "exhausted-" + UUID.randomUUID();
        var original = message(envelope(id), id);
        original.getMessageProperties().setHeader(InboxRabbitListener.RETRY_HEADER, 3);
        sendConfirmed(original);
        var rejected = rabbit.receive("dlx." + SERVICE, 10000);
        assertThat(rejected).isNotNull();
        assertThat(rejected.getBody()).isEqualTo(original.getBody());
        assertThat(rejected.getMessageProperties().getHeaders().get(InboxRabbitListener.FAILURE_HEADER)).isEqualTo("retry-exhausted");
        assertAmount("0.00");
        assertThat(consumed()).isZero();
        for (int level=1;level<=3;level++) assertThat(ready("retry." + SERVICE + "." + level)).isZero();
    }

    @Test void ambientDatabaseTransactionRetainsOriginalDeliveryWithoutApplyingOrAcknowledgingIt() throws Exception {
        String id = "ambient-" + UUID.randomUUID();
        var original = message(envelope(id), id);
        sendConfirmed(original);
        var handled = new AtomicInteger();
        var listener = listener(event -> {
            handled.incrementAndGet();
            jdbc.update("UPDATE inbox_fixture_effects SET amount=amount+1 WHERE id=1");
        });
        try (var connection = clientFactory().newConnection(); var channel = connection.createChannel()) {
            var delivery = channel.basicGet(queue, false);
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                try {
                    listener.onMessage(convert(delivery), channel);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                status.setRollbackOnly();
            });
            assertThat(handled.get()).isZero();
            assertThat(consumed()).isZero();
            assertAmount("0.00");
            var retained = channel.basicGet(queue, false);
            assertThat(retained).isNotNull();
            assertThat(retained.getBody()).isEqualTo(original.getBody());
            assertThat(retained.getProps().getMessageId()).isEqualTo(id);
            listener.onMessage(convert(retained), channel);
        }
        assertThat(handled.get()).isEqualTo(1);
        assertThat(consumed()).isEqualTo(1);
        assertAmount("1.00");
    }

    private InboxRabbitListener listener(InboxProcessor.Handler handler) {
        return new InboxRabbitListener(inbox, rabbit, SERVICE, new InboxSubscriptionConfiguration.Subscription() {
            public String consumer() { return "fixture-consumer"; }
            public String eventType() { return TYPE; }
            public boolean accepts(io.cloudevents.CloudEvent event) {
                return "synthetic-tenant".equals(event.getExtension("tenantid"));
            }
            public void apply(io.cloudevents.CloudEvent event) throws Exception { handler.handle(event); }
        }, Duration.ofSeconds(5));
    }
    private void start(InboxRabbitListener listener) {
        container = new SimpleMessageListenerContainer(factory);
        container.setQueueNames(queue);
        container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        container.setPrefetchCount(1);
        container.setDefaultRequeueRejected(false);
        container.setMessageListener((ChannelAwareMessageListener) (message, channel) -> {
            deliveredBodies.add(message.getBody().clone());
            deliveredTimes.add(System.nanoTime());
            deliveredProperties.add(message.getMessageProperties());
            try { listener.onMessage(message, channel); }
            catch (Exception failure) { asynchronousFailure.set(failure); throw failure; }
        });
        container.start();
        await(() -> container.getActiveConsumerCount() == 1, 10);
    }
    private void sendConfirmed(Message message) throws Exception {
        var correlation = new CorrelationData();
        rabbit.send("domain.events", ROUTING, message, correlation);
        assertThat(correlation.getFuture().get(10, TimeUnit.SECONDS).isAck()).isTrue();
        assertThat(correlation.getReturned()).isNull();
    }
    private com.rabbitmq.client.ConnectionFactory clientFactory() {
        var client = new com.rabbitmq.client.ConnectionFactory();
        client.setHost(broker.getHost()); client.setPort(broker.getAmqpPort());
        client.setUsername(broker.getAdminUsername()); client.setPassword(broker.getAdminPassword());
        client.setVirtualHost(virtualHost);
        client.setAutomaticRecoveryEnabled(false);
        return client;
    }
    private static Message convert(GetResponse response) {
        assertThat(response).isNotNull();
        return new Message(response.getBody(), new DefaultMessagePropertiesConverter().toMessageProperties(
                response.getProps(), response.getEnvelope(), StandardCharsets.UTF_8.name()));
    }
    private static byte[] envelope(String id) {
        return serialized(CloudEventBuilder.v1().withId(id).withSource(URI.create("/synthetic-broker-source"))
                .withSubject("synthetic-aggregate").withType(TYPE).withTime(OffsetDateTime.parse("2026-01-02T03:04:05Z"))
                .withExtension("tenantid", "synthetic-tenant").withExtension("aggregateversion", "0")
                .withExtension("traceid", "synthetic-origin-trace").withExtension("releaseid", "synthetic-approved-release")
                .withData("application/json", "{\"fixture\":true}".getBytes(StandardCharsets.UTF_8)).build());
    }
    private static io.cloudevents.CloudEvent decoded(byte[] body) {
        return EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).deserialize(body);
    }
    private static byte[] serialized(io.cloudevents.CloudEvent event) {
        return EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).serialize(event);
    }
    private static Message message(byte[] body, String id) {
        var properties = new MessageProperties(); properties.setContentType(JsonFormat.CONTENT_TYPE);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT); properties.setMessageId(id);
        return new Message(body, properties);
    }
    private int ready(String name) { var info = admin.getQueueInfo(name); return info == null ? 0 : info.getMessageCount(); }
    private static int consumed() { return jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class); }
    private static void assertAmount(String value) {
        assertThat(jdbc.queryForObject("SELECT amount FROM inbox_fixture_effects WHERE id=1", BigDecimal.class)).isEqualByComparingTo(value);
    }
    private static void await(BooleanSupplier condition, int seconds) {
        long deadline = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            try { Thread.sleep(20); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }
        assertThat(condition.getAsBoolean()).as("Condition within %s seconds", seconds).isTrue();
    }
}
