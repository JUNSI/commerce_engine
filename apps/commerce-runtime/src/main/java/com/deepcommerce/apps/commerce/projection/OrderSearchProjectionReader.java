package com.deepcommerce.apps.commerce.projection;

import io.cloudevents.CloudEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Worker boundary for validated local order projection facts. */
@Service
@Profile("commerce-worker")
public class OrderSearchProjectionReader {
    private final OrderSearchProjectionOrigin origins;

    OrderSearchProjectionReader(OrderSearchProjectionOrigin origins) {
        this.origins = origins;
    }

    public OrderSearchProjection read(CloudEvent incoming) {
        return origins.load(incoming).snapshot();
    }

    public OrderSearchProjection readStored(String eventId) {
        return origins.load(eventId).snapshot();
    }
}
