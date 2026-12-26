package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;

import io.cloudevents.CloudEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Worker boundary for validated local order projection facts. */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="ce.order-search.enabled", havingValue="true")
@Profile("commerce-worker")
public class OrderSearchProjectionReader {
    private final OrderSearchProjectionOrigin origins;

    OrderSearchProjectionReader(OrderSearchProjectionOrigin origins) {
        this.origins = origins;
    }

    public OrderProjectionSnapshot read(CloudEvent incoming) {
        return origins.load(incoming).snapshot();
    }

    public OrderProjectionSnapshot readStored(String eventId) {
        return origins.load(eventId).snapshot();
    }
}
