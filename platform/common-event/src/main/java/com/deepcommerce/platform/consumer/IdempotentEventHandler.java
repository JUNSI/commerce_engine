package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import org.springframework.util.ClassUtils;

/** The processor, rather than a self-invoked annotation, owns the database transaction boundary. */
public abstract class IdempotentEventHandler implements EventConsumer {
    private final InboxProcessor inbox;

    protected IdempotentEventHandler(InboxProcessor inbox) { this.inbox = inbox; }

    @Override
    public final void consume(CloudEvent event) {
        inbox.consume(ClassUtils.getUserClass(this).getName(), getEventType(), event, this::doHandle);
    }

    protected abstract void doHandle(CloudEvent event) throws Exception;
}
