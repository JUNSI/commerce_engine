package com.deepcommerce.order.adapter.amqp;

import com.deepcommerce.order.application.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventListener {
    private final OrderService orderService;

    @RabbitListener(queuesToDeclare = @Queue("order.payment.completed"))
    public void onPaymentCompleted(String event) {
        log.info("Received payment.completed: {}", event);
        Long orderId = extractOrderId(event);
        if (orderId != null) {
            orderService.onPaymentCompleted(orderId);
        }
    }

    @RabbitListener(queuesToDeclare = @Queue("order.oms.allocated"))
    public void onOmsAllocated(String event) {
        log.info("Received oms.allocated: {}", event);
        Long orderId = extractOrderId(event);
        if (orderId != null) {
            orderService.onOmsAllocated(orderId);
        }
    }

    @RabbitListener(queuesToDeclare = @Queue("order.logistics.delivered"))
    public void onLogisticsDelivered(String event) {
        log.info("Received logistics.delivered: {}", event);
        Long orderId = extractOrderId(event);
        if (orderId != null) {
            orderService.onLogisticsDelivered(orderId);
        }
    }

    private Long extractOrderId(String event) {
        try {
            return Long.valueOf(event.replaceAll(".*\"orderId\":\\s*", "").replaceAll("[^0-9].*", ""));
        } catch (Exception e) {
            log.warn("Failed to extract orderId from event: {}", event);
            return null;
        }
    }
}
