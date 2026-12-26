package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.platform.consumer.InboxProcessor;
import com.deepcommerce.platform.consumer.InboxRabbitListener;
import com.deepcommerce.platform.messaging.config.InboxQueueTopology;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Enables the durable inbox listener, processor and queue topology for the
 * commerce runtime only when {@code ce.inbox.enabled=true}.
 */
@Configuration
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
@Import({InboxProcessor.class, InboxRabbitListener.class, InboxQueueTopology.class})
public class CommerceInboxConfiguration {
}
