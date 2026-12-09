package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.DiscrepancyRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.ClassUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(classes = IntegrationRuntimeApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class IntegrationRuntimeStartupTest extends AbstractIntegrationTest {
    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Test
    void startsWithOwnedTransportSchemaAndBroker() {
        assertThat(context.getBean(MessageAuditRepository.class).count()).isZero();
        assertThat(context.getBean(DiscrepancyRepository.class).count()).isZero();
        assertThat(context.getBean(ReconciliationTaskRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        verifyOutboxDelivery(context, context);
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("integration");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(5);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.integration")).isNotNull();

        var health = http.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
        assertThat(http.postForEntity("/internal/integration/oms/fixture/handoffs", Map.of("requestReference", "ref"), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void otherApplicationsCannotInstallRepositoriesIntoTheTransportRuntime() {
        for (String bean : new String[]{
                "orderRepository",
                "paymentRepository",
                "configEntryRepository",
                "fieldMappingRepository",
                "omsCallbackController"
        }) {
            assertThat(context.containsBean(bean)).as("bean %s", bean).isFalse();
        }
        for (String repository : new String[]{
                "com.deepcommerce.order.domain.repository.OrderRepository",
                "com.deepcommerce.payment.domain.repository.PaymentRepository",
                "com.deepcommerce.configuration.domain.repository.ConfigEntryRepository",
                "com.deepcommerce.paywechatadapter.adapter.WechatPayAdapter"
        }) {
            assertThat(ClassUtils.isPresent(repository, getClass().getClassLoader()))
                    .as("class %s", repository).isFalse();
        }
    }

    @Test
    void unconfiguredRuntimeConnectorRefusesDispatch() {
        var registry = context.getBean(AdapterRegistry.class);
        var request = new OmsOperationRequest(new OperationScope("fixture", "not-configured"),
                "fixture-request", new OmsCommand.Handoff("fixture-order"));
        var result = registry.operateOms("not-configured", request);
        assertThat(result.status()).isEqualTo(OperationStatus.MISCONFIGURED);
        assertThat(result.externalOperationId()).isNull();
    }

    /** Exercise the normal application beans and owned DB/broker, including the writer's transaction proxy. */
    private static void verifyOutboxDelivery(org.springframework.context.ApplicationContext writerContext,
                                             org.springframework.context.ApplicationContext relayContext) {
        var admin = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitAdmin.class);
        var rabbit = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        var queue = "runtime-outbox-" + java.util.UUID.randomUUID();
        admin.declareQueue(new org.springframework.amqp.core.Queue(queue, false));
        admin.declareBinding(new org.springframework.amqp.core.Binding(queue,
                org.springframework.amqp.core.Binding.DestinationType.QUEUE, "domain.events", queue, null));
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                writerContext.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var writer = writerContext.getBean(com.deepcommerce.platform.outbox.OutboxWriter.class);
        var event = tx.execute(status -> writer.append(new com.deepcommerce.platform.outbox.OutboxCreationFacts(
                "runtime-fixture-tenant", "runtime-fixture-source", 1L, "runtime-origin-trace", "synthetic-approved-release",
                null, null, null, null), "fixture", "runtime-aggregate", "fixture.runtime.v1", "{}", queue));
        try {
            relayContext.getBean(com.deepcommerce.platform.outbox.OutboxRelayPoller.class).pollAndRelay();
            var message = rabbit.receive(queue, 5000);
            assertThat(message).isNotNull();
            assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.getEventId());
            assertThat(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("runtime-fixture-tenant", "runtime-origin-trace", "synthetic-approved-release");
            assertThat(writerContext.getBean(com.deepcommerce.platform.outbox.OutboxEventRepository.class)
                    .findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
            var scheduler = relayContext.getBean(org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class);
            assertThat(scheduler.getScheduledTasks()).hasSize(1);
            // Prove the normal owner beans share an atomic Inbox transaction, including across API/Worker contexts.
            var inboxId = "inbox-" + java.util.UUID.randomUUID();
            var envelope = io.cloudevents.core.builder.CloudEventBuilder.v1().withId(inboxId)
                    .withSource(java.net.URI.create("/runtime-inbox-fixture")).withSubject(inboxId)
                    .withType("fixture.inbox.v1").withExtension("tenantid", "runtime-fixture-tenant")
                    .withExtension("aggregateversion", "1").build();
            var ownerJdbc = writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            try {
                assertThat(writerContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored ->
                                ownerJdbc.update("INSERT INTO idempotency_records(idempotency_key,in_flight,expires_at) "
                                        + "VALUES(?,false,TIMESTAMPADD(HOUR,1,UTC_TIMESTAMP(3)))", inboxId)))
                        .isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.APPLIED);
                assertThat(relayContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored -> {
                            throw new IllegalStateException("Duplicate handler must not run");
                        })).isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.DUPLICATE);
                assertThat(ownerJdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE idempotency_key=?",
                        Integer.class, inboxId)).isEqualTo(1);
            } finally {
                ownerJdbc.update("DELETE FROM consumed_events WHERE event_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND handler_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM inbox_aggregate_versions WHERE aggregate_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND consumer_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM idempotency_records WHERE idempotency_key=?", inboxId);
            }
        } finally {
            admin.deleteQueue(queue);
            writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class)
                    .update("DELETE FROM outbox_events WHERE event_id=?", event.getEventId());
        }
    }
}
