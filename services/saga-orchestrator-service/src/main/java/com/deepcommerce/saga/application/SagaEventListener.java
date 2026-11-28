package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class SagaEventListener {

    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaEngine sagaEngine;

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = "saga.resume.events", durable = "true"),
            exchange = @Exchange(value = "domain.events", type = "topic"),
            key = "order.risk.released"
    ))
    public void onRiskReleased(CloudEvent event) {
        String orderId = extractOrderId(event);
        if (orderId == null) return;

        sagaInstanceRepository.findBySagaKey(orderId).ifPresent(instance -> {
            if (SagaStatus.PAUSED.name().equals(instance.getStatus())) {
                log.info("Resuming saga {} on event {}", instance.getSagaKey(), event.getType());
                sagaEngine.resumeSaga(instance.getId());
                sagaEngine.continueSaga(instance.getId());
            }
        });
    }

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = "saga.async.completed", durable = "true"),
            exchange = @Exchange(value = "domain.events", type = "topic"),
            key = {"payment.completed", "oms.handoff.accepted"}
    ))
    public void onAsyncStepCompleted(CloudEvent event) {
        String orderId = extractOrderId(event);
        if (orderId == null) return;

        sagaInstanceRepository.findBySagaKey(orderId).ifPresent(instance -> {
            if (SagaStatus.IN_PROGRESS.name().equals(instance.getStatus())) {
                log.info("Continuing saga {} on async event {}", instance.getSagaKey(), event.getType());
                sagaEngine.continueSaga(instance.getId());
            }
        });
    }

    private String extractOrderId(CloudEvent event) {
        if (event.getExtension("aggregateid") != null) {
            return event.getExtension("aggregateid").toString();
        }
        try {
            String payload = new String(event.getData().toBytes(), StandardCharsets.UTF_8);
            // Simple heuristic: extract orderId from JSON payload
            if (payload.contains("orderId")) {
                int idx = payload.indexOf("orderId");
                int start = payload.indexOf('"', idx + 8);
                int end = payload.indexOf('"', start + 1);
                return payload.substring(start + 1, end);
            }
        } catch (Exception e) {
            log.debug("Could not extract orderId from event {}", event.getId());
        }
        return null;
    }
}
