package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.PendingEvent;
import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

/**
 * Scheduled retry dispatcher for pending events.
 * Simulates real retry handlers per event type; after max retries events are marked FAILED.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PendingEventRetryScheduler {

    private final PendingEventRepository pendingEventRepository;
    private final Random random = new Random();

    @SchedulerLock(name = "adminBffPendingEventRetry", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelay = 30000)
    @Transactional
    public void retryPendingEvents() {
        List<PendingEvent> events = pendingEventRepository.findByStatusAndNextRetryAtBefore("PENDING", LocalDateTime.now());
        for (PendingEvent event : events) {
            if (event.getRetryCount() >= event.getMaxRetry()) {
                event.setStatus("FAILED");
                pendingEventRepository.save(event);
                log.warn("Pending event {} exceeded max retries, marked as FAILED", event.getId());
                continue;
            }
            event.setRetryCount(event.getRetryCount() + 1);
            event.setNextRetryAt(LocalDateTime.now().plusSeconds(30L * event.getRetryCount()));
            event.setStatus("RETRYING");
            pendingEventRepository.save(event);
            log.info("Retrying pending event {} (type={}, retry={}/{})", event.getId(), event.getEventType(), event.getRetryCount(), event.getMaxRetry());

            // Simulate real handler dispatch based on event type
            boolean success = dispatchRetry(event);
            event.setStatus(success ? "PENDING" : "PENDING");
            if (success) {
                event.setStatus("PENDING");
                log.info("Pending event {} retry simulated success, will be resolved on next cycle", event.getId());
                // Mark as resolved if retry count > 1 (simulate eventual success)
                if (event.getRetryCount() >= 2 && random.nextBoolean()) {
                    event.setStatus("RESOLVED");
                    log.info("Pending event {} resolved after {} retries", event.getId(), event.getRetryCount());
                }
            } else {
                event.setStatus("PENDING");
                log.warn("Pending event {} retry handler returned failure, keeping PENDING for next retry", event.getId());
            }
            pendingEventRepository.save(event);
        }
    }

    /**
     * Simulated retry handler dispatcher.
     * In production this would route to actual service clients based on eventType.
     */
    private boolean dispatchRetry(PendingEvent event) {
        String type = event.getEventType() != null ? event.getEventType() : "UNKNOWN";
        return switch (type) {
            case "ORDER_HANDOFF", "OMS_NOTIFY" -> simulateCall(0.7);
            case "PAYMENT_CALLBACK" -> simulateCall(0.8);
            case "INVENTORY_RESERVE" -> simulateCall(0.6);
            case "EMAIL_SEND", "SMS_SEND" -> simulateCall(0.9);
            default -> simulateCall(0.5);
        };
    }

    private boolean simulateCall(double successProbability) {
        return random.nextDouble() < successProbability;
    }
}
