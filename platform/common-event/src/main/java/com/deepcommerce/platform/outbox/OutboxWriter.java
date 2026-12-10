package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.trace.TraceContext;
import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OutboxWriter {
    private final OutboxEventRepository repository;

    public void write(String aggregateType, String aggregateId, String eventType, CloudEvent event) {
        OutboxEvent outbox = new OutboxEvent();
        outbox.setAggregateType(aggregateType);
        outbox.setAggregateId(aggregateId);
        outbox.setEventType(eventType);
        outbox.setPayload(CloudEventUtils.toMap(event).toString());
        outbox.setTraceId(TraceContext.getTraceId().orElse(null));
        outbox.setEventVersion(event.getSpecVersion().toString());
        outbox.setAggregateVersion(readLongExtension(event, "aggregateversion"));
        outbox.setProcessedAt(null);
        repository.save(outbox);
    }

    private Long readLongExtension(CloudEvent event, String name) {
        Object val = event.getExtension(name);
        if (val == null) return null;
        try {
            return Long.parseLong(val.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
