package com.deepcommerce.platform.publisher;

import io.cloudevents.CloudEvent;

public interface EventPublisher {
    void publish(CloudEvent event);
    void publish(String topic, CloudEvent event);
}
