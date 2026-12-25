package com.deepcommerce.platform.consumer;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.trace.TraceContext;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
public class InboxRabbitListener {
    private final InboxProcessor inboxProcessor;
    private final List<InboxEventHandler> handlers;

    public InboxRabbitListener(InboxProcessor inboxProcessor, ObjectProvider<InboxEventHandler> handlers) {
        this.inboxProcessor = inboxProcessor;
        this.handlers = handlers == null ? List.of() : handlers.orderedStream().toList();
    }

    @RabbitListener(queues = "${ce.inbox.queue:commerce.inbox}")
    public void onMessage(Message message) {
        CloudEvent event;
        try {
            event = EventFormatProvider.getInstance()
                .resolveFormat(JsonFormat.CONTENT_TYPE)
                .deserialize(message.getBody());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Inbox message is not a valid CloudEvent", e);
        }
        if (event == null || event.getType() == null) {
            throw new IllegalArgumentException("CloudEvent type is required");
        }
        List<InboxEventHandler> matching = handlers.stream()
            .filter(handler -> handler.eventTypes() != null && handler.eventTypes().contains(event.getType()))
            .toList();
        if (matching.isEmpty()) {
            throw new IllegalStateException("No inbox handler registered for event type: " + event.getType());
        }
        Object traceExt = event.getExtension("traceid");
        Object tenantExt = event.getExtension("tenantid");
        String previousTrace = TraceContext.getTraceId().orElse(null);
        String previousTenant = TraceContext.getTenantId().orElse(null);
        try {
            if (traceExt != null && !traceExt.toString().isBlank()) TraceContext.setTraceId(traceExt.toString());
            if (tenantExt != null && !tenantExt.toString().isBlank()) TraceContext.setTenantId(tenantExt.toString());
            for (InboxEventHandler handler : matching) {
                InboxProcessor.Outcome outcome = inboxProcessor.consume(
                    handler.handlerName(), event.getType(), event, (InboxProcessor.Handler) handler::handle);
                log.debug("Inbox dispatch: handler={} type={} id={} outcome={}",
                    handler.handlerName(), event.getType(), event.getId(), outcome);
            }
        } finally {
            if (previousTrace == null) TraceContext.clear(); else TraceContext.setTraceId(previousTrace);
            if (previousTenant != null) TraceContext.setTenantId(previousTenant);
        }
    }
}
