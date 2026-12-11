package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InboxProcessorTest {

    @Mock
    ConsumedEventRepository repository;

    @InjectMocks
    InboxProcessor inboxProcessor;

    @Test
    void consume_applied_newEvent() {
        CloudEvent event = buildEvent("order.created", null);
        when(repository.findByEventIdAndHandlerName(any(), any())).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        AtomicBoolean handled = new AtomicBoolean(false);
        inboxProcessor.consume("test-handler", "order.created", event, (Consumer<CloudEvent>) ev -> handled.set(true));

        assertTrue(handled.get());
        verify(repository, times(2)).save(any());
    }

    @Test
    void consume_duplicate_existingEvent() {
        CloudEvent event = buildEvent("order.created", null);
        ConsumedEvent existing = new ConsumedEvent();
        existing.setEventId(event.getId());
        existing.setOutcome(ConsumedEvent.InboxOutcome.APPLIED);
        when(repository.findByEventIdAndHandlerName(event.getId(), "test-handler"))
                .thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        inboxProcessor.consume("test-handler", "order.created", event, (Consumer<CloudEvent>) ev -> fail("Should not handle duplicate"));

        assertEquals(ConsumedEvent.InboxOutcome.DUPLICATE, existing.getOutcome());
        verify(repository, times(1)).save(any());
    }

    @Test
    void consume_stale_oldVersion() {
        CloudEvent event = buildEvent("order.updated", "5");
        when(repository.findByEventIdAndHandlerName(any(), any())).thenReturn(Optional.empty());
        when(repository.findMaxAggregateVersion("Order", "ORD-001", "test-handler")).thenReturn(10L);
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        inboxProcessor.consume("test-handler", "order.updated", event, (Consumer<CloudEvent>) ev -> fail("Should not handle stale"));

        verify(repository, times(2)).save(any());
    }

    @Test
    void consume_failed_handlerThrows() {
        CloudEvent event = buildEvent("order.created", null);
        when(repository.findByEventIdAndHandlerName(any(), any())).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThrows(RuntimeException.class, () ->
            inboxProcessor.consume("test-handler", "order.created", event, (Consumer<CloudEvent>) ev -> {
                throw new RuntimeException("boom");
            })
        );
    }

    private CloudEvent buildEvent(String type, String aggregateVersion) {
        CloudEventBuilder builder = CloudEventBuilder.v1()
                .withId(UUID.randomUUID().toString())
                .withSource(URI.create("/Order"))
                .withType(type)
                .withExtension("aggregatetype", "Order")
                .withExtension("aggregateid", "ORD-001");
        if (aggregateVersion != null) {
            builder.withExtension("aggregateversion", aggregateVersion);
        }
        return builder.build();
    }
}
