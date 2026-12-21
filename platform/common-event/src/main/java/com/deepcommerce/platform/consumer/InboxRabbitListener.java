package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Slf4j
@Component
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
public class InboxRabbitListener {
    private final InboxProcessor inboxProcessor;
    private final List<InboxEventHandler> handlers;

    public InboxRabbitListener(InboxProcessor inboxProcessor, List<InboxEventHandler> handlers) {
        this.inboxProcessor = inboxProcessor;
        this.handlers = handlers == null ? List.of() : handlers;
    }

    @RabbitListener(queues = "${ce.inbox.queue:commerce.inbox}")
    public void onMessage(CloudEvent event) {
        if (event == null || event.getType() == null) {
            throw new IllegalArgumentException("CloudEvent type is required");
        }
        List<InboxEventHandler> matching = handlers.stream()
            .filter(handler -> handler.eventTypes() != null && handler.eventTypes().contains(event.getType()))
            .toList();
        if (matching.isEmpty()) {
            throw new IllegalStateException("No inbox handler registered for event type: " + event.getType());
        }
        for (InboxEventHandler handler : matching) {
            InboxProcessor.Outcome outcome = inboxProcessor.consume(
                handler.handlerName(), event.getType(), event, (InboxProcessor.Handler) handler::handle);
            log.debug("Inbox dispatch: handler={} type={} id={} outcome={}",
                handler.handlerName(), event.getType(), event.getId(), outcome);
        }
    }
}
