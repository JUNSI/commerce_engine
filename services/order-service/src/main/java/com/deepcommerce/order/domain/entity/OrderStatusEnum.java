package com.deepcommerce.order.domain.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Order status state machine (17 states, R2-501).
 * Terminal states: COMPLETED, CANCELLED, RETURNED, FULFILLED.
 */
@Getter
@RequiredArgsConstructor
public enum OrderStatusEnum {
    DRAFT("草稿", false),
    PENDING_PAYMENT("待支付", false),
    CONFIRMED("已确认", false),
    PAID("已支付", false),
    RISK_REVIEW("风控复核中", false),
    ALLOCATING("配货中", false),
    ALLOCATED("已配货", false),
    HANDOFF("已移交OMS", false),
    SHIPPED("已发货", false),
    PARTIAL_SHIPPED("部分发货", false),
    DELIVERED("已送达", false),
    COMPLETED("已完成", true),
    CANCELLED("已取消", true),
    RETURNING("退货中", false),
    RETURNED("已退货", true),
    EXCHANGING("换货中", false),
    FULFILLED("已履约", true);

    private final String displayName;
    private final boolean terminal;

    /**
     * Validates if a transition from current to target is allowed.
     * R2-501: 17-state migration matrix.
     */
    public boolean canTransitionTo(OrderStatusEnum target) {
        return switch (this) {
            case DRAFT -> target == PENDING_PAYMENT || target == CONFIRMED || target == CANCELLED || target == RISK_REVIEW;
            case PENDING_PAYMENT -> target == PAID || target == CANCELLED || target == RISK_REVIEW;
            case CONFIRMED -> target == PENDING_PAYMENT || target == PAID || target == CANCELLED || target == RISK_REVIEW;
            case PAID -> target == ALLOCATING || target == ALLOCATED || target == CANCELLED;
            case RISK_REVIEW -> target == PAID || target == CANCELLED; // manualAccept→PAID, manualReject→CANCELLED
            case ALLOCATING -> target == ALLOCATED || target == CANCELLED;
            case ALLOCATED -> target == HANDOFF || target == SHIPPED || target == PARTIAL_SHIPPED || target == CANCELLED;
            case HANDOFF -> target == SHIPPED || target == PARTIAL_SHIPPED || target == CANCELLED;
            case SHIPPED -> target == DELIVERED || target == PARTIAL_SHIPPED;
            case PARTIAL_SHIPPED -> target == DELIVERED || target == SHIPPED;
            case DELIVERED -> target == COMPLETED || target == RETURNING || target == EXCHANGING;
            case RETURNING -> target == RETURNED || target == COMPLETED;
            case EXCHANGING -> target == COMPLETED || target == FULFILLED;
            case COMPLETED -> target == RETURNING || target == EXCHANGING;
            default -> false;
        };
    }
}
