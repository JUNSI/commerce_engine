package com.deepcommerce.order.domain.service;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderStatusEnum;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Order state machine (R2-501/502).
 * 17-state migration with conditional update (optimistic locking).
 */
@Slf4j
@Component
public class OrderStateMachine {

    public void validateTransition(Order order, OrderStatusEnum targetStatus) {
        OrderStatusEnum current = OrderStatusEnum.valueOf(order.getStatus());
        if (current == targetStatus) {
            log.warn("Order {} is already in status {}", order.getId(), current);
            return;
        }
        if (!current.canTransitionTo(targetStatus)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    String.format("Cannot transition from %s to %s", current, targetStatus));
        }
    }

    public void transition(Order order, OrderStatusEnum targetStatus) {
        validateTransition(order, targetStatus);
        OrderStatusEnum from = OrderStatusEnum.valueOf(order.getStatus());
        order.setStatus(targetStatus.name());
        log.info("Order {} transitioned from {} to {}", order.getId(), from, targetStatus);
    }

    /**
     * Conditional transition with optimistic locking.
     * R2-502: throws 409 Conflict on concurrent modification.
     */
    public void conditionalTransition(Order order, OrderStatusEnum targetStatus, Long expectedVersion) {
        validateTransition(order, targetStatus);
        if (expectedVersion != null && !expectedVersion.equals(order.getVersion())) {
            log.warn("Order {} version mismatch: expected={} actual={}",
                    order.getId(), expectedVersion, order.getVersion());
            throw new DcException(DcErrorCode.CONCURRENT_UPDATE,
                    "Order was modified by another transaction. Please refresh and retry.");
        }
        OrderStatusEnum from = OrderStatusEnum.valueOf(order.getStatus());
        order.setStatus(targetStatus.name());
        log.info("Order {} conditionally transitioned from {} to {} (version={})",
                order.getId(), from, targetStatus, order.getVersion());
    }

    /**
     * Wraps save to catch optimistic locking failures and translate to 409.
     */
    public Order safeSave(java.util.function.Supplier<Order> saveAction) {
        try {
            return saveAction.get();
        } catch (OptimisticLockingFailureException e) {
            log.error("Concurrent order update conflict", e);
            throw new DcException(DcErrorCode.CONCURRENT_UPDATE,
                    "Concurrent update conflict. Only one transaction succeeds.");
        }
    }
}
