package com.deepcommerce.apps.commerce;

import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import com.deepcommerce.platform.outbox.OutboxWriter;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = CommerceRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=commerce-runtime", "CE_COMMERCE_ROLE=commerce-worker",
                "spring.main.web-application-type=none"})
@ActiveProfiles("commerce-worker")
class CommerceRuntimeWorkerStartupTest extends CommerceRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("dispatcherServlet")).isFalse();
        assertThat(context.containsBean("checkoutOrderEndpoint")).isFalse();
        assertThat(context.containsBean("commerceOrderExportWorker")).isTrue();
        assertThat(context.containsBean("orderSearchReplayCommand")).isTrue();
        assertThat(context.getBeansOfType(OutboxRelayPoller.class)).hasSize(1);
    }

    @Test
    void scheduledWorkerDeliversOnlyAfterTheOrderTransactionCommits() {
        var admin = context.getBean(RabbitAdmin.class);
        var template = context.getBean(RabbitTemplate.class);
        var writer = context.getBean(OutboxWriter.class);
        var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        var jdbc = context.getBean(JdbcTemplate.class);
        var key = "fixture." + java.util.UUID.randomUUID();
        var queue = new Queue(key, false, false, false);
        admin.declareQueue(queue);
        try {
            admin.declareBinding(BindingBuilder.bind(queue)
                    .to(context.getBean("commerceDomainEvents", TopicExchange.class)).with(key));
            var event = tx.execute(status -> {
                jdbc.update("INSERT INTO orders(order_no,channel,status,total_amount,currency)"
                        + " VALUES ('worker-test','WEB','PENDING',12.34,'CNY')");
                var facts = new OutboxCreationFacts("tenant", "commerce", 1L, "trace", "release",
                        "correlation", "WEB", null, "worker-test");
                var row = writer.append(facts, "order", "worker-test", "fixture.committed", "{}", key);
                assertThat(template.receive(key, 300)).isNull();
                return row;
            });
            var message = template.receive(key, 10000);
            assertThat(message).isNotNull();
            assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.getEventId());
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE event_id=?"
                            + " AND processed_at IS NOT NULL AND lease_token IS NULL", Integer.class,
                            event.getEventId())).isEqualTo(1));
        } finally {
            admin.deleteQueue(key);
        }
    }
}
