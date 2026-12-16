package com.deepcommerce.order.infrastructure.event;

import com.deepcommerce.order.domain.entity.Order;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Scheduling a projection never contacts Elasticsearch from the order transaction. */
@Component
public class OrderSearchEventListener {
    private final ObjectProvider<OrderProjectionCapture> capture;

    public OrderSearchEventListener(ObjectProvider<OrderProjectionCapture> capture) {
        this.capture = capture;
    }

    public void requestProjection(Order order) {
        capture.ifAvailable(writer -> writer.requestProjection(order));
    }
}
