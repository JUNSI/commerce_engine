package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;

public interface EventConsumer {
    void consume(CloudEvent event);
    String getEventType();
}
