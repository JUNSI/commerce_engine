package com.deepcommerce.platform.consumer;

import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.rabbitmq.client.Channel;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Explicit MANUAL-ack delivery frame. A handler returns only after its durable completion barrier.
 * Local Inbox and idempotent external projections supply different barriers; this frame never joins an ambient DB transaction.
 * Failure handoff is mandatory/confirmed before ACK; a crash in that gap can duplicate the unchanged stored body. */
@Slf4j
public final class ConfirmedRabbitDelivery implements ChannelAwareMessageListener {
    @FunctionalInterface
    public interface CommittedHandler { void handle(CloudEvent event) throws Exception; }
    public static final String RETRY_HEADER = "ce-inbox-retry";
    public static final String DISPOSITION_HEADER = "ce-inbox-disposition";
    public static final String FAILURE_HEADER = "ce-inbox-failure";
    private final RabbitTemplate publisher;
    private final String service;
    private final String consumer;
    private final String expectedType;
    private final CommittedHandler handler;
    private final long confirmTimeoutMs;

    public ConfirmedRabbitDelivery(RabbitTemplate publisher, String service, String consumer,
                                  String expectedType, CommittedHandler handler, Duration confirmTimeout) {
        this.publisher = java.util.Objects.requireNonNull(publisher, "publisher");
        if (service == null || !service.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("Explicit canonical service name is required");
        }
        if (consumer == null || consumer.isBlank() || !consumer.equals(consumer.strip())
                || consumer.codePointCount(0, consumer.length()) > 128
                || expectedType == null || expectedType.isBlank() || !expectedType.equals(expectedType.strip())
                || expectedType.codePointCount(0, expectedType.length()) > 128) {
            throw new IllegalArgumentException("Explicit canonical consumer and event type are required");
        }
        if (confirmTimeout == null || confirmTimeout.toMillis() <= 0) throw new IllegalArgumentException("Positive confirmation timeout is required");
        if (!Boolean.TRUE.equals(publisher.isMandatoryFor(new Message(new byte[0], new MessageProperties())))
                || !publisher.getConnectionFactory().isPublisherConfirms()
                || !publisher.getConnectionFactory().isPublisherReturns()) {
            throw new IllegalArgumentException("Inbox handoff requires mandatory correlated confirms and returns");
        }
        this.service = service;
        this.consumer = consumer;
        this.expectedType = expectedType;
        this.handler = java.util.Objects.requireNonNull(handler, "handler");
        this.confirmTimeoutMs = confirmTimeout.toMillis();
    }

    @Override
    public void onMessage(Message original, Channel channel) throws Exception {
        // Never settle a source delivery while an unknown outer database transaction can still roll back.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            log.warn("Inbox requires an independent delivery transaction: consumer={}", consumer);
            channel.basicNack(original.getMessageProperties().getDeliveryTag(), false, true);
            return;
        }
        int retry = 0;
        String disposition = null;
        String failure = null;
        try {
            retry = retryCount(original);
            CloudEvent event;
            try {
                event = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).deserialize(original.getBody());
            } catch (RuntimeException invalid) {
                throw new InvalidInboxEventException("Invalid structured CloudEvent", invalid);
            }
            if (event == null || !expectedType.equals(event.getType())) {
                throw new InvalidInboxEventException("Unexpected structured event type");
            }
            if (event.getId() == null || !event.getId().equals(original.getMessageProperties().getMessageId())) {
                throw new InvalidInboxEventException("AMQP and CloudEvent identifiers must match");
            }
            handler.handle(event);
        } catch (InvalidInboxEventException invalid) {
            disposition = "invalid";
            failure = "invalid-event";
        } catch (InboxReconciliationRequiredException unresolved) {
            disposition = "quarantine";
            failure = "reconciliation-required";
        } catch (Exception rejected) {
            boolean transientFailure = retryable(rejected);
            disposition = transientFailure && retry < 3 ? "retry" : "quarantine";
            failure = transientFailure ? (retry < 3 ? "transient-handler" : "retry-exhausted") : "unclassified-handler";
        }
        // Success is acknowledged only after the supplied durable completion barrier returned.
        // Consumer ACK failures stay outside the processing catch: never misclassify an accepted event as invalid.
        if (disposition == null) channel.basicAck(original.getMessageProperties().getDeliveryTag(), false);
        else handoff(original, channel, disposition, failure, retry);
    }

    private int retryCount(Message original) {
        Object value = original.getMessageProperties().getHeader(RETRY_HEADER);
        if (value == null) return 0;
        if (!(value instanceof Integer || value instanceof Long) || ((Number) value).longValue() < 0
                || ((Number) value).longValue() > 3) {
            throw new InvalidInboxEventException("Invalid internal Inbox retry count");
        }
        return ((Number) value).intValue();
    }

    private void handoff(Message original, Channel channel, String disposition, String failure, int retry) throws Exception {
        var properties = MessagePropertiesBuilder.fromClonedProperties(original.getMessageProperties()).build();
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        // Message expiration must not erase retry/quarantine evidence; queue TTL still supplies existing backoff.
        if (properties.getExpiration() != null) properties.setHeader("ce-inbox-original-expiration", properties.getExpiration());
        properties.setExpiration(null);
        properties.setHeader(DISPOSITION_HEADER, disposition);
        properties.setHeader(FAILURE_HEADER, failure);
        properties.setHeader(RETRY_HEADER, "retry".equals(disposition) ? retry + 1 : retry);
        var forwarded = new Message(original.getBody(), properties);
        String exchange = "retry".equals(disposition) ? "" : RetryDlxTopology.DLX_EXCHANGE;
        String routingKey = "retry".equals(disposition) ? "retry." + service + "." + (retry + 1) : "dlx." + service;
        try {
            if (!Boolean.TRUE.equals(publisher.isMandatoryFor(forwarded))) {
                throw new AmqpException("Inbox handoff must require mandatory routing for this message");
            }
            // Attempt correlation is unique; the CloudEvent/message identity remains the original one.
            var correlation = new CorrelationData(UUID.randomUUID().toString());
            publisher.send(exchange, routingKey, forwarded, correlation);
            var confirm = correlation.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null) {
                throw new AmqpException("Inbox handoff was not confirmed and routed");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            channel.basicNack(original.getMessageProperties().getDeliveryTag(), false, true);
            return;
        } catch (Exception unavailable) {
            // Failed/unknown handoff never ACKs away the only known stored source delivery.
            log.warn("Inbox handoff retained source: consumer={} route={}", consumer, routingKey);
            channel.basicNack(original.getMessageProperties().getDeliveryTag(), false, true);
            return;
        }
        channel.basicAck(original.getMessageProperties().getDeliveryTag(), false);
    }

    private static boolean retryable(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof RetryableInboxException || current instanceof TransientDataAccessException
                    || current instanceof RecoverableDataAccessException || current instanceof java.sql.SQLTransientException
                    || current instanceof java.sql.SQLRecoverableException) return true;
            if (current instanceof java.sql.SQLException sql && sql.getSQLState() != null
                    && sql.getSQLState().startsWith("08")) return true;
            if (current.getCause() == current) break;
        }
        return false;
    }
}
