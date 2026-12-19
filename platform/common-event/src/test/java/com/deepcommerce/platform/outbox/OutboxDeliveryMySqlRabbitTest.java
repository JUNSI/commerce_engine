package com.deepcommerce.platform.outbox;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.config.RabbitEventConfig;
import com.deepcommerce.platform.trace.TraceContext;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.*;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Real owner migrations, Hibernate, transaction manager and broker; no disabled-without-Docker escape. */
@Testcontainers
class OutboxDeliveryMySqlRabbitTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29").withDatabaseName("outbox_reliability");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-alpine");
    static AnnotationConfigApplicationContext context;
    static OutboxEventRepository repository;
    static OutboxLeaseService leases;
    static OutboxWriter writer;
    static JdbcTemplate jdbc;
    static TransactionTemplate transaction;
    CachingConnectionFactory factory;
    RabbitTemplate rabbit;
    RabbitAdmin admin;
    String queue;
    String key;

    static OutboxCreationFacts facts() {
        return new OutboxCreationFacts("MAISON-A", "fixture-commerce", 7L, "origin-trace", "approved-synthetic-release-17",
                "original-correlation", "boutique", "SH-FIXTURE", "original-business-key");
    }

    @BeforeAll static void database() {
        context = new AnnotationConfigApplicationContext(Database.class);
        repository = context.getBean(OutboxEventRepository.class);
        leases = context.getBean(OutboxLeaseService.class);
        writer = context.getBean(OutboxWriter.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
    }

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM orders");
        factory = new CachingConnectionFactory(broker.getHost(), broker.getAmqpPort());
        factory.setUsername(broker.getAdminUsername());
        factory.setPassword(broker.getAdminPassword());
        rabbit = new RabbitEventConfig().rabbitTemplate(factory, new RabbitEventConfig().jsonMessageConverter());
        admin = new RabbitAdmin(factory);
        admin.declareExchange(new TopicExchange("domain.events", true, false));
        queue = "outbox-test-" + UUID.randomUUID();
        key = "test." + UUID.randomUUID();
        admin.declareQueue(new org.springframework.amqp.core.Queue(queue, true));
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", key, null));
        TraceContext.clear();
    }

    @AfterEach void cleanup() {
        TraceContext.clear();
        admin.deleteQueue(queue);
        factory.destroy();
    }

    @AfterAll static void closeContext() { context.close(); }

    @Test void businessAndOutboxCommitAndRollbackTogetherAndRejectIndependentWrites() {
        assertThatThrownBy(() -> writer.append(facts(), "order", "P1", "order.created.v1", "{}", key))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(() -> repository.save(OutboxEvent.create(facts(), "order", "P1", "event.v1", "{}", key)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(() -> transaction.execute(status -> {
            insertOrder("rollback-order");
            writer.append(facts(), "order", "rollback-order", "order.created.v1", "{}", key);
            throw new IllegalStateException("Business operation failed after enqueue");
        })).hasMessageContaining("Business operation failed");
        assertThat(repository.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isZero();
        transaction.executeWithoutResult(status -> {
            insertOrder("committed-order");
            writer.append(facts(), "order", "committed-order", "order.created.v1", "{}", key);
        });
        assertThat(repository.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test void missingTrustedProviderRollsBackBusinessRatherThanInventingFacts() {
        assertThatThrownBy(() -> transaction.execute(status -> {
            insertOrder("no-provider");
            writer.enqueue("order", "no-provider", "order.created.v1", "{}", key);
            return null;
        })).hasMessageContaining("Trusted Outbox creation facts provider");
        assertThat(repository.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isZero();
        assertThatThrownBy(() -> new OutboxCreationFacts(null, "svc", 1L, "trace", "release", null, null, null, null))
                .hasMessageContaining("tenantId");
        assertThatThrownBy(() -> new OutboxCreationFacts("tenant", "svc", null, "trace", "release", null, null, null, null))
                .hasMessageContaining("aggregateVersion");
        assertThatThrownBy(() -> new OutboxCreationFacts("tenant", "svc", 1L, "trace", null, null, null, null, null))
                .hasMessageContaining("releaseId");
    }

    @Test void supplementaryTenantSurvivesMysqlLeaseAndRabbitDelivery() {
        String tenant = "\uD840\uDC00".repeat(64);
        var origin = new OutboxCreationFacts(tenant, "fixture-commerce", 7L, "origin-trace",
                "approved-synthetic-release-17", null, "WEB", null, "order-7");
        var event = transaction.execute(status ->
                writer.append(origin, "order", "order-7", "order.created.v1", "{}", key));
        assertThat(repository.findById(event.getId()).orElseThrow().getTenantId()).isEqualTo(tenant);
        relay().pollAndRelay();
        var received = rabbit.receive(queue, 5000);
        assertThat(received).isNotNull();
        assertThat(CloudEventUtils.toMap(decode(received))).containsEntry("tenantid", tenant);
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
    }

    @Test void acknowledgedRoutedPersistentEventUsesCreationSnapshotDespiteDifferentPollingMdc() {
        var event = append(key);
        TraceContext.setTenantId("ATTACKER-POLLING-TENANT");
        TraceContext.setTraceId("polling-trace");
        TraceContext.setChannel("polling-channel");
        relay().pollAndRelay();
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
        var received = rabbit.receive(queue, 5000);
        assertThat(received).isNotNull();
        assertThat(received.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(received.getMessageProperties().getMessageId()).isEqualTo(event.getEventId());
        var cloud = decode(received);
        assertThat(cloud.getId()).isEqualTo(event.getEventId());
        assertThat(cloud.getSubject()).isEqualTo("order-7");
        assertThat(cloud.getTime().toInstant()).isEqualTo(event.getCreatedAt());
        assertThat(CloudEventUtils.toMap(cloud)).containsEntry("tenantid", "MAISON-A")
                .containsEntry("traceid", "origin-trace").containsEntry("releaseid", "approved-synthetic-release-17")
                .containsEntry("aggregateversion", "7").containsEntry("channel", "boutique")
                .containsEntry("correlationid", "original-correlation");
        assertThat(rabbit.receive(queue)).isNull();
    }

    @Test void mandatoryReturnEvenWithBrokerAckRetainsRowAndRetriesSameId() throws Exception {
        admin.removeBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", key, null));
        var returned = new org.springframework.amqp.rabbit.connection.CorrelationData();
        rabbit.send("domain.events", key, new Message(new byte[0]), returned);
        assertThat(returned.getFuture().get(10, TimeUnit.SECONDS).isAck()).isTrue();
        assertThat(returned.getReturned()).isNotNull();
        var event = append(key);
        relay().pollAndRelay();
        assertRetained(event);
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", key, null));
        expire(event);
        relay().pollAndRelay();
        assertThat(decode(rabbit.receive(queue, 5000)).getId()).isEqualTo(event.getEventId());
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
    }

    @Test void realBrokerNackFromRejectPublishOverflowRetainsThenRecovers() throws Exception {
        admin.deleteQueue(queue);
        admin.declareQueue(new org.springframework.amqp.core.Queue(queue, true, false, false, Map.of("x-max-length", 1, "x-overflow", "reject-publish")));
        admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", key, null));
        var fill = new org.springframework.amqp.rabbit.connection.CorrelationData();
        rabbit.send("domain.events", key, new Message("fill".getBytes(StandardCharsets.UTF_8)), fill);
        assertThat(fill.getFuture().get(10, TimeUnit.SECONDS).isAck()).isTrue();
        var rejection = new org.springframework.amqp.rabbit.connection.CorrelationData();
        rabbit.send("domain.events", key, new Message("must-nack".getBytes(StandardCharsets.UTF_8)), rejection);
        assertThat(rejection.getFuture().get(10, TimeUnit.SECONDS).isAck()).isFalse();
        assertThat(rejection.getReturned()).isNull();
        var event = append(key);
        relay().pollAndRelay();
        assertRetained(event);
        assertThat(new String(rabbit.receive(queue, 5000).getBody(), StandardCharsets.UTF_8)).isEqualTo("fill");
        expire(event);
        relay().pollAndRelay();
        assertThat(decode(rabbit.receive(queue, 5000)).getId()).isEqualTo(event.getEventId());
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
    }

    @Test void connectionLossRetainsCommittedRowAndRecoveryUsesSameIdentity() throws Exception {
        var event = append(key);
        // Establish a live connection before taking the real broker application offline.
        rabbit.execute(channel -> channel.isOpen());
        assertThat(broker.execInContainer("rabbitmqctl", "stop_app").getExitCode()).isZero();
        try {
            relay().pollAndRelay();
            assertRetained(event);
        } finally {
            assertThat(broker.execInContainer("rabbitmqctl", "start_app").getExitCode()).isZero();
        }
        expire(event);
        relay().pollAndRelay();
        assertThat(decode(rabbit.receive(queue, 5000)).getId()).isEqualTo(event.getEventId());
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
    }

    @Test void crashAfterConfirmedPublishBeforeDatabaseCompletionAllowsSameIdDuplicate() throws Exception {
        var event = append(key);
        var claimed = leases.claim(Duration.ofSeconds(30)).orElseThrow();
        var correlation = new org.springframework.amqp.rabbit.connection.CorrelationData(event.getEventId());
        var format = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE);
        rabbit.send("domain.events", key, new Message(format.serialize(CloudEventUtils.fromOutbox(claimed.event()))), correlation);
        assertThat(correlation.getFuture().get(10, TimeUnit.SECONDS).isAck()).isTrue();
        assertThat(correlation.getReturned()).isNull();
        // Simulated process termination point: the durable claim stays committed, no completion call happens.
        assertRetained(event);
        assertThat(leases.claim(Duration.ofSeconds(30))).isEmpty();
        expire(event);
        var restartedRelay = relay();
        restartedRelay.pollAndRelay();
        var beforeCrash = rabbit.receive(queue, 5000);
        var afterCrash = rabbit.receive(queue, 5000);
        assertThat(decode(beforeCrash).getId()).isEqualTo(event.getEventId());
        assertThat(decode(afterCrash).getId()).isEqualTo(event.getEventId());
        assertThat(afterCrash.getBody()).isEqualTo(beforeCrash.getBody());
        assertThat(repository.findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
        assertThat(leases.complete(claimed)).isFalse();
    }

    @Test void expiredLeaseCanBeClaimedAndOldOwnerCannotCompleteNewClaim() {
        var event = append(key);
        var first = leases.claim(Duration.ofSeconds(30)).orElseThrow();
        assertThat(leases.claim(Duration.ofSeconds(30))).isEmpty();
        expire(event);
        var second = leases.claim(Duration.ofSeconds(30)).orElseThrow();
        assertThat(second.event().getEventId()).isEqualTo(event.getEventId());
        assertThat(second.token()).isNotEqualTo(first.token());
        assertThat(leases.complete(first)).isFalse();
        assertRetained(event);
        assertThat(leases.complete(second)).isTrue();
    }

    @Test void twoConcurrentRelaysNeverPublishSameLiveClaim() throws Exception {
        for (int i = 0; i < 20; i++) append(key);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 2; i++) tasks.add(pool.submit(() -> {
                ready.countDown();
                try { start.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                relay().pollAndRelay();
            }));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (var task : tasks) task.get(30, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        var ids = new HashSet<String>();
        for (int i = 0; i < 20; i++) assertThat(ids.add(decode(rabbit.receive(queue, 5000)).getId())).isTrue();
        assertThat(ids).hasSize(20);
        assertThat(rabbit.receive(queue)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE processed_at IS NOT NULL", Integer.class)).isEqualTo(20);
    }

    @Test void legacyIncompleteContextIsQuarantinedAndDoesNotBlockNewEvents() {
        jdbc.update("INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload) VALUES('legacy','old','event.v1','{}')");
        var event = append(key);
        relay().pollAndRelay();
        assertThat(decode(rabbit.receive(queue, 5000)).getId()).isEqualTo(event.getEventId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE event_id IS NULL AND processed_at IS NULL AND lease_token IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test void unsafeRabbitConfigurationAndInvalidLeaseFailClosed() {
        var unsafe = new RabbitTemplate(factory);
        assertThatThrownBy(() -> new OutboxRelayPoller(leases, unsafe, 30000, 1000)).hasMessageContaining("mandatory");
        assertThatThrownBy(() -> new OutboxRelayPoller(leases, rabbit, 1000, 1000)).hasMessageContaining("lease");
    }

    @Test void persistedEnvelopeUsesTheFrozenOrderCreatedPositiveFixture() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = java.nio.file.Path.of(System.getProperty("user.dir"), "..", "..");
        var fixture = mapper.readTree(root.resolve("scripts/tests/fixtures/events/order.created.valid.json").toFile());
        var facts = new OutboxCreationFacts("MAISON-A", "fixture-commerce", 7L, "origin-trace", "approved-synthetic-release-17",
                "original-correlation", "WEB", "SH-FIXTURE", fixture.get("bizkey").asText());
        var event = transaction.execute(status -> writer.append(facts, "order", fixture.get("data").get("orderId").asText(),
                fixture.get("type").asText(), fixture.get("data").toString(), key));
        relay().pollAndRelay();
        var received = rabbit.receive(queue, 5000);
        var envelope = mapper.readTree(received.getBody());
        assertThat(envelope.get("id").asText()).isEqualTo(event.getEventId());
        assertThat(envelope.get("type").asText()).isEqualTo("com.deepcommerce.order.created");
        assertThat(envelope.get("data")).isEqualTo(fixture.get("data"));
        // This fresh broker-received artifact is also validated with the repository's Draft 2020-12 gate.
        java.nio.file.Files.write(java.nio.file.Path.of("target", "outbox-order-created-envelope.json"), received.getBody());
    }

    @Test void interruptionRetainsInflightClaimAndDoesNotLeaseMoreRows() {
        var first = append(key);
        var untouched = append(key);
        var interrupting = new RabbitTemplate(factory) {
            @Override public void send(String exchange, String routingKey, Message message,
                                       org.springframework.amqp.rabbit.connection.CorrelationData correlation) {
                Thread.currentThread().interrupt();
                // Deliberately do not complete the confirm future: shutdown interrupts the wait.
            }
        };
        interrupting.setMandatory(true);
        try {
            new OutboxRelayPoller(leases, interrupting, 30000, 5000).pollAndRelay();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertRetained(first);
            assertThat(repository.findById(untouched.getId()).orElseThrow().getLeaseToken()).isNull();
        } finally { Thread.interrupted(); }
    }

    private OutboxEvent append(String destination) {
        return transaction.execute(status -> writer.append(facts(), "order", "order-7", "order.created.v1", "{\"fixture\":true}", destination));
    }
    private void insertOrder(String number) {
        jdbc.update("INSERT INTO orders(order_no,channel,total_amount,currency,status) VALUES(?,'WEB',12.34,'CNY','PENDING')", number);
    }
    private OutboxRelayPoller relay() { return new OutboxRelayPoller(leases, rabbit, 30000, 5000); }
    private static CloudEvent decode(Message message) {
        assertThat(message).isNotNull();
        return EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).deserialize(message.getBody());
    }
    private void expire(OutboxEvent event) {
        jdbc.update("UPDATE outbox_events SET lease_until=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(3)) WHERE id=?", event.getId());
    }
    private void assertRetained(OutboxEvent event) {
        var row = repository.findById(event.getId()).orElseThrow();
        assertThat(row.getProcessedAt()).isNull();
        assertThat(row.getEventId()).isEqualTo(event.getEventId());
        assertThat(row.getLeaseToken()).isNotBlank();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = OutboxEventRepository.class)
    @Import({OutboxWriter.class, OutboxLeaseService.class})
    static class Database {
        @Bean DataSource dataSource() {
            var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            new ApplicationMigrationComposer().prepare("commerce", ds).migrate();
            return ds;
        }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setPackagesToScan("com.deepcommerce.platform.outbox");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.jdbc.time_zone", "UTC"));
            return factory;
        }
        @Bean PlatformTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }
    }
}
