package com.deepcommerce.adminbff.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * RabbitMQ queue monitoring service.
 * Probes predefined core queues for message count and consumer count.
 */
@Slf4j
@Service
public class RabbitMqMonitorService {

    private final RabbitTemplate rabbitTemplate;

    private static final List<String> CORE_QUEUES = List.of(
            "order.created",
            "payment.callback",
            "inventory.sync",
            "notification.send",
            "approval.requested",
            "care.ticket.created"
    );

    public RabbitMqMonitorService(ObjectProvider<RabbitTemplate> rabbitTemplateProvider) {
        this.rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
    }

    public List<QueueInfo> probeQueues() {
        List<QueueInfo> result = new ArrayList<>();
        if (rabbitTemplate == null) {
            for (String queueName : CORE_QUEUES) {
                result.add(new QueueInfo(queueName, 0, 0, "DISABLED"));
            }
            return result;
        }
        for (String queueName : CORE_QUEUES) {
            try {
                var declareOk = rabbitTemplate.execute(channel -> channel.queueDeclarePassive(queueName));
                if (declareOk != null) {
                    result.add(new QueueInfo(
                            queueName,
                            declareOk.getMessageCount(),
                            declareOk.getConsumerCount(),
                            "ACTIVE"
                    ));
                }
            } catch (Exception e) {
                log.warn("Queue {} not found or inaccessible: {}", queueName, e.getMessage());
                result.add(new QueueInfo(queueName, 0, 0, "NOT_FOUND"));
            }
        }
        return result;
    }

    public record QueueInfo(String name, int messages, int consumers, String status) {}
}
