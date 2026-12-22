package com.deepcommerce.adminbff.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * RabbitMQ queue monitoring service.
 * Probes predefined core queues for message count and consumer count.
 * Also probes DLQ (Dead Letter Queue) variants.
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

    private static final List<String> DLQ_PATTERNS = List.of(
            "order.created.dlq",
            "payment.callback.dlq",
            "inventory.sync.dlq",
            "notification.send.dlq",
            "approval.requested.dlq",
            "care.ticket.created.dlq",
            "dlx.order.created",
            "dlx.payment.callback",
            "dlx.inventory.sync",
            "dead.letter.queue"
    );

    public RabbitMqMonitorService(ObjectProvider<RabbitTemplate> rabbitTemplateProvider) {
        this.rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
    }

    public List<String> coreQueueNames() {
        return CORE_QUEUES;
    }

    public List<String> dlqQueueNames() {
        return DLQ_PATTERNS;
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

    /**
     * Probe real DLQ queues. If none exist, returns an empty list.
     * Callers should fall back to synthetic DLQ data based on failed call logs.
     */
    public List<DlqInfo> probeDlqQueues() {
        List<DlqInfo> result = new ArrayList<>();
        if (rabbitTemplate == null) {
            return result;
        }
        for (String queueName : DLQ_PATTERNS) {
            try {
                var declareOk = rabbitTemplate.execute(channel -> channel.queueDeclarePassive(queueName));
                if (declareOk != null && declareOk.getMessageCount() > 0) {
                    result.add(new DlqInfo(
                            queueName,
                            declareOk.getMessageCount(),
                            "ACTIVE",
                            "RabbitMQ DLX",
                            null
                    ));
                }
            } catch (Exception e) {
                // DLQ queue does not exist, which is expected if not configured
                log.debug("DLQ queue {} not found: {}", queueName, e.getMessage());
            }
        }
        return result;
    }

    public record QueueInfo(String name, int messages, int consumers, String status) {}

    public record DlqInfo(String queue, int messageCount, String status, String source, String lastError) {}
}
