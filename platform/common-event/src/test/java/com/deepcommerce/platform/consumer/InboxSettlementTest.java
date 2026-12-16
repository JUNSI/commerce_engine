package com.deepcommerce.platform.consumer;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.ChannelCallback;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InboxSettlementTest {
    private final InboxProcessor processor = mock(InboxProcessor.class);
    private final RabbitTemplate publisher = mock(RabbitTemplate.class);
    private final Channel channel = mock(Channel.class);
    private final InboxSubscriptionConfiguration.Subscription subscription =
            mock(InboxSubscriptionConfiguration.Subscription.class);
    private InboxRabbitListener listener;
    private Message original;

    @BeforeEach
    void setup() {
        var factory = mock(ConnectionFactory.class);
        when(factory.isPublisherConfirms()).thenReturn(true);
        when(factory.isPublisherReturns()).thenReturn(true);
        when(publisher.getConnectionFactory()).thenReturn(factory);
        when(publisher.isMandatoryFor(any(Message.class))).thenReturn(true);
        when(subscription.eventType()).thenReturn("fixture.changed");
        when(subscription.consumer()).thenReturn("fixture-handler");
        listener = new InboxRabbitListener(processor, publisher, "fixture", subscription, Duration.ofSeconds(1));
        var event = CloudEventBuilder.v1().withId("original").withType("fixture.changed")
                .withSource(URI.create("/Order")).withSubject("order")
                .withExtension("tenantid", "A").withExtension("aggregateversion", "0")
                .withData("application/json", new byte[]{123, 125}).build();
        var properties = new MessageProperties();
        properties.setMessageId("original");
        properties.setDeliveryTag(7L);
        original = new Message(EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE)
                .serialize(event), properties);
    }

    @Test
    void subscriptionDefaultsOffAndMissingBusinessHandlerCannotStart() {
        var context = new ApplicationContextRunner().withUserConfiguration(InboxSubscriptionConfiguration.class)
                .withBean(InboxProcessor.class, () -> processor).withBean(RabbitTemplate.class, () -> publisher)
                .withPropertyValues("spring.application.name=fixture", "ce.inbox.queue=fixture.inbox");
        context.run(app -> assertFalse(app.containsBean("inboxContainer")));
        context.withPropertyValues("ce.inbox.enabled=true").run(app -> {
            assertNotNull(app.getStartupFailure());
            assertTrue(app.getStartupFailure().getMessage().contains("Subscription"));
        });
        var container = new InboxSubscriptionConfiguration().inboxContainer(processor, publisher,
                subscription, "fixture", "fixture.inbox");
        assertEquals(AcknowledgeMode.MANUAL, container.getAcknowledgeMode());
        assertArrayEquals(new String[]{"fixture.inbox"}, container.getQueueNames());
    }

    @Test
    void missingRetryBindingPreventsConsumerStartup() throws Exception {
        var container = new InboxSubscriptionConfiguration().inboxContainer(processor, publisher,
                subscription, "fixture", "fixture.inbox");
        when(publisher.execute(org.mockito.ArgumentMatchers.<ChannelCallback<AMQP.Queue.BindOk>>any())).thenAnswer(invocation ->
                invocation.<ChannelCallback<?>>getArgument(0).doInRabbit(channel));
        var failure = assertThrows(AmqpException.class, container::start);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertEquals("Inbox retry binding was not confirmed", failure.getCause().getMessage());
        verify(channel).queueBind("fixture.inbox", "domain.events", "fixture.retry.*");
        assertFalse(container.isRunning());
        assertEquals(0, container.getActiveConsumerCount());
        verifyNoInteractions(processor);
    }

    @Test
    void authorizedDeliveryAcknowledgesOnlyAfterProcessorReturns() throws Exception {
        when(subscription.accepts(any())).thenReturn(true);
        when(processor.consume(any(), any(), any(), any())).thenAnswer(call -> {
            verifyNoInteractions(channel);
            return InboxProcessor.Outcome.APPLIED;
        });
        listener.onMessage(original, channel);
        var order = inOrder(subscription, processor, channel);
        order.verify(subscription).accepts(any(CloudEvent.class));
        order.verify(processor).consume(eq("fixture-handler"), eq("fixture.changed"), any(), any());
        order.verify(channel).basicAck(7L, false);
    }

    @Test
    void foreignTenantRequiresConfirmedQuarantineAndNeverEntersDatabase() throws Exception {
        doAnswer(call -> {
            Message copy = call.getArgument(2);
            assertArrayEquals(original.getBody(), copy.getBody());
            assertEquals("original", copy.getMessageProperties().getMessageId());
            assertEquals("invalid", copy.getMessageProperties().getHeaders().get(InboxRabbitListener.DISPOSITION_HEADER));
            verifyNoInteractions(channel);
            CorrelationData confirmation = call.getArgument(3);
            confirmation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(publisher).send(eq("domain.events.dlx"), eq("dlx.fixture"), any(Message.class), any(CorrelationData.class));
        listener.onMessage(original, channel);
        verifyNoInteractions(processor);
        verify(channel).basicAck(7L, false);
    }

    @Test
    void mismatchedMessageIdAndNegativeHandoffKeepOriginalDelivery() throws Exception {
        original.getMessageProperties().setMessageId("other");
        doAnswer(call -> {
            CorrelationData confirmation = call.getArgument(3);
            confirmation.getFuture().complete(new CorrelationData.Confirm(false, "fixture"));
            return null;
        }).when(publisher).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        listener.onMessage(original, channel);
        verify(subscription, never()).accepts(any());
        verifyNoInteractions(processor);
        verify(channel).basicNack(7L, false, true);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }

    @Test
    void ambientTransactionNeverSettlesBeforeCommit() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            listener.onMessage(original, channel);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        verifyNoInteractions(processor);
        verify(channel).basicNack(7L, false, true);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }
}
