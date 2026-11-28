package com.deepcommerce.platform.messaging;

import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Utility to send delayed messages via RabbitMQ DLX/TTL queues.
 *
 * <p>Usage:
 * <pre>
 *   delayedMessageSender.sendPaymentWait(orderId, payload);
 *   delayedMessageSender.sendOrderPendingExpire(orderId, payload);
 * </pre>
 *
 * <p>The message is routed to a dedicated TTL queue, sits until TTL expires,
 * then is dead-lettered to {@code domain.events} with the appropriate routing key.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DelayedMessageSender {

    private final RabbitTemplate rabbitTemplate;

    public void sendPaymentWait(String orderId, String payload) {
        send(RabbitDlxTopology.DELAY_PAYMENT_QUEUE, orderId, payload, "payment.waiting.expired");
    }

    public void sendOrderPendingExpire(String orderId, String payload) {
        send(RabbitDlxTopology.DELAY_ORDER_QUEUE, orderId, payload, "order.pending.expired");
    }

    public void sendInventoryReservationExpire(String reservationId, String payload) {
        send(RabbitDlxTopology.DELAY_INVENTORY_QUEUE, reservationId, payload, "inventory.reservation.expired");
    }

    public void sendSagaStepTimeout(String sagaKey, String payload) {
        send(RabbitDlxTopology.DELAY_SAGA_QUEUE, sagaKey, payload, "saga.step.timeout");
    }

    private void send(String queue, String correlationId, String payload, String routingKey) {
        try {
            MessageProperties props = new MessageProperties();
            props.setCorrelationId(correlationId);
            props.setContentType("application/json");
            props.setHeader("x-original-routing-key", routingKey);
            Message message = new Message(payload.getBytes(StandardCharsets.UTF_8), props);
            rabbitTemplate.send("", queue, message);
            log.debug("Delayed message sent to queue={} correlationId={} routingKey={}", queue, correlationId, routingKey);
        } catch (AmqpException e) {
            log.error("Failed to send delayed message to queue={} correlationId={}", queue, correlationId, e);
            throw e;
        }
    }
}
