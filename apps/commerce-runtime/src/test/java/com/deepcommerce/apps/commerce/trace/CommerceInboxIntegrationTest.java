package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.InboxProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
@TestPropertySource(properties = {
    "spring.main.web-application-type=servlet",
    "spring.datasource.url=jdbc:h2:mem:inbox_runtime_test;DB_CLOSE_DELAY=-1;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.rabbitmq.listener.auto-startup=false",
    "ce.inbox.enabled=false",
    "ce.outbox.relay.enabled=false",
    "ce.synthetic.enabled=false"
})
class CommerceInboxIntegrationTest {

    @MockBean(name = "commerceTopology")
    private RabbitAdmin commerceTopology;

    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ObjectMapper objectMapper;
    @Autowired TraceService traceService;
    @Autowired TraceEventRepository traceEventRepository;

    @Test
    void inboxProcessorPersistsConsumedEventAndJpaTraceAtomicallyAndDeduplicates() {
        TraceService spyTrace = spy(traceService);
        ObjectMapper localMapper = new ObjectMapper();
        InboxProcessor processor = new InboxProcessor(dataSource, transactionManager);
        PaymentSettlementInboxHandler handler = new PaymentSettlementInboxHandler(spyTrace, localMapper);
        String type = PaymentSettlementInboxHandler.EVENT_TYPE;

        String payload = "{\"paymentNo\":\"PAY-INBOX-1\",\"intentNo\":\"PINT-INBOX-1\","
            + "\"quoteNo\":\"QTE-INBOX-1\",\"orderNo\":\"ORD-INBOX-1\",\"amount\":100.00,"
            + "\"currency\":\"CNY\",\"tenantId\":\"maison-a\"}";
        CloudEvent event = CloudEventUtils.build("payment-runtime", type, "payment", "PAY-INBOX-1",
            payload.getBytes(StandardCharsets.UTF_8), "1.0", 1L, "evt-inbox-1",
            "maison-a", "trace-inbox-1", null, null, null, null);

        InboxProcessor.Outcome first = processor.consume(handler.handlerName(), type, event, (InboxProcessor.Handler) handler::handle);
        assertThat(first).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(traceEventRepository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc(
            "maison-a", "ORD-INBOX-1")).extracting(TraceEvent::getStageKey).containsExactly("payment-settlement");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer consumed = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            Integer.class, "evt-inbox-1", handler.handlerName());
        assertThat(consumed).isEqualTo(1);

        InboxProcessor.Outcome duplicate = processor.consume(handler.handlerName(), type, event, (InboxProcessor.Handler) handler::handle);
        assertThat(duplicate).isEqualTo(InboxProcessor.Outcome.DUPLICATE);
        assertThat(traceEventRepository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc(
            "maison-a", "ORD-INBOX-1")).hasSize(1);

        CloudEvent failing = CloudEventUtils.build("payment-runtime", type, "payment", "PAY-INBOX-2",
            payload.replace("ORD-INBOX-1", "ORD-INBOX-2").getBytes(StandardCharsets.UTF_8), "1.0", 2L,
            "evt-inbox-2", "maison-a", "trace-inbox-2", null, null, null, null);
        assertThatThrownBy(() -> processor.consume(handler.handlerName(), type, failing,
            (InboxProcessor.Handler) ev -> {
                spyTrace.record("maison-a", "ORD-INBOX-2", "payment-runtime", "Payment",
                    "payment-settlement", "success", "should rollback",
                    java.util.Map.of("paymentNo", "PAY-INBOX-2"));
                throw new IllegalStateException("boom");
            })).isInstanceOf(RuntimeException.class);
        assertThat(traceEventRepository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc(
            "maison-a", "ORD-INBOX-2")).isEmpty();
        Integer failedConsumed = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = 'evt-inbox-2'", Integer.class);
        assertThat(failedConsumed).isZero();
    }
}
