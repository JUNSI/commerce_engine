package com.deepcommerce.apps.commerce.projection;

import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Publishes an original durable envelope with a separate correlation for each broker attempt. */
final class ConfirmedOutboxPublisher {
    public record Receipt(boolean acknowledged, boolean returned) {
        public boolean routed() {
            return acknowledged && !returned;
        }
    }

    private ConfirmedOutboxPublisher() {
    }

    public static Receipt publish(RabbitTemplate rabbit, String exchange, String routingKey, CloudEvent event,
            String attemptId, Duration confirmTimeout) throws InterruptedException, ExecutionException, TimeoutException {
        byte[] body = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).serialize(event);
        var properties = new MessageProperties();
        properties.setContentType(JsonFormat.CONTENT_TYPE);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setMessageId(event.getId());
        var message = new Message(body, properties);
        if (!Boolean.TRUE.equals(rabbit.isMandatoryFor(message)) || !rabbit.getConnectionFactory().isPublisherConfirms()
                || !rabbit.getConnectionFactory().isPublisherReturns()) {
            throw new IllegalStateException("Outbox requires mandatory routing, correlated confirms and returns");
        }
        var correlation = new CorrelationData(attemptId);
        rabbit.send(exchange, routingKey, message, correlation);
        // Spring populates the mandatory return before completing the ACK future.
        var confirm = correlation.getFuture().get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
        return new Receipt(confirm.isAck(), correlation.getReturned() != null);
    }
}
