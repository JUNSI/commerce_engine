package com.deepcommerce.saga.adapter.messaging;

import com.deepcommerce.saga.application.SagaEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class SagaAsyncConsumer {

    private final SagaEngine sagaEngine;

    @RabbitListener(queues = "saga.async.steps")
    public void onAsyncStepComplete(Map<String, Object> message) {
        Number sagaInstanceId = (Number) message.get("sagaInstanceId");
        String stepName = (String) message.get("stepName");
        String sagaKey = (String) message.get("sagaKey");
        log.info("Async step callback received: saga={}, step={}", sagaKey, stepName);
        if (sagaInstanceId != null) {
            sagaEngine.continueSaga(sagaInstanceId.longValue());
        }
    }
}
