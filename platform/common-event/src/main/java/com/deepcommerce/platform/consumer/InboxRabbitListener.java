package com.deepcommerce.platform.consumer;

import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import java.time.Duration;

/** Local database Inbox consumer. The unchanged delivery frame settles only after InboxProcessor commits.
 * Producer authentication and authority for tenant claims remain the caller's transport boundary. */
public final class InboxRabbitListener implements ChannelAwareMessageListener {
    public static final String RETRY_HEADER = ConfirmedRabbitDelivery.RETRY_HEADER;
    public static final String DISPOSITION_HEADER = ConfirmedRabbitDelivery.DISPOSITION_HEADER;
    public static final String FAILURE_HEADER = ConfirmedRabbitDelivery.FAILURE_HEADER;
    private final ConfirmedRabbitDelivery delivery;

    public InboxRabbitListener(InboxProcessor inbox, RabbitTemplate publisher, String service,
                               InboxSubscriptionConfiguration.Subscription subscription, Duration confirmTimeout) {
        java.util.Objects.requireNonNull(inbox, "inbox");
        var consumer = subscription.consumer();
        var type = subscription.eventType();
        delivery = new ConfirmedRabbitDelivery(publisher, service, consumer, type, event -> {
            if (!subscription.accepts(event)) {
                throw new InvalidInboxEventException("Event outside the configured subscription");
            }
            inbox.consume(consumer, type, event, subscription::apply);
        }, confirmTimeout);
    }

    @Override
    public void onMessage(Message message, Channel channel) throws Exception { delivery.onMessage(message, channel); }
}
