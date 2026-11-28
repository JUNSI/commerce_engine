package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@RequiredArgsConstructor
public abstract class IdempotentEventHandler implements EventConsumer {

    private final ConsumedEventRepository consumedEventRepository;

    @Override
    @Transactional
    public void consume(CloudEvent event) {
        String eventId = event.getId();
        if (consumedEventRepository.existsByEventId(eventId)) {
            log.debug("Event already consumed: {} ({})", eventId, getEventType());
            return;
        }
        try {
            doHandle(event);
            ConsumedEvent record = new ConsumedEvent();
            record.setEventId(eventId);
            record.setEventType(getEventType());
            record.setHandlerName(this.getClass().getName());
            consumedEventRepository.save(record);
        } catch (Exception e) {
            log.error("Failed to handle event: {} ({})", eventId, getEventType(), e);
            throw e;
        }
    }

    protected abstract void doHandle(CloudEvent event);
}
