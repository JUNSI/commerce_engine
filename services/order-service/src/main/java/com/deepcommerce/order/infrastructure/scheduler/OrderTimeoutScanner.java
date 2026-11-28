package com.deepcommerce.order.infrastructure.scheduler;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderStatusEnum;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.service.OrderStateMachine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Scans for expired DRAFT orders and auto-cancels them.
 * Default expiry: 30 minutes from creation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderTimeoutScanner {

    private final OrderRepository orderRepository;
    private final OrderStateMachine stateMachine;

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void scanAndCancelExpiredDrafts() {
        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<Order> expired = orderRepository.findByStatusAndCreatedAtBefore(
                OrderStatusEnum.DRAFT.name(), cutoff);

        if (expired.isEmpty()) {
            return;
        }

        log.info("Found {} expired DRAFT orders to cancel", expired.size());
        for (Order order : expired) {
            try {
                stateMachine.transition(order, OrderStatusEnum.CANCELLED);
                orderRepository.save(order);
                log.info("Auto-cancelled expired DRAFT order {}", order.getOrderNo());
            } catch (Exception e) {
                log.error("Failed to auto-cancel expired order {}: {}", order.getOrderNo(), e.getMessage());
            }
        }
    }
}
