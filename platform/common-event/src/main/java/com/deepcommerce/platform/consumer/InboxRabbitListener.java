package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

@Slf4j
@Component
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
@RequiredArgsConstructor
public class InboxRabbitListener {
    private final InboxProcessor inboxProcessor;

    @RabbitListener(queues = "${ce.inbox.queue:commerce.inbox}")
    public void onMessage(CloudEvent event) {
        inboxProcessor.consume("commerce-runtime", event.getType(), event, (Consumer<CloudEvent>) this::dispatch);
    }

    private void dispatch(CloudEvent event) {
        log.info("Inbox dispatch: type={}, id={}", event.getType(), event.getId());
        // TODO: route to concrete handler by event type
    }
}
