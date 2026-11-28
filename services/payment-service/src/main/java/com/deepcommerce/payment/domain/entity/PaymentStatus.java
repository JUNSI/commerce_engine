package com.deepcommerce.payment.domain.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Payment status state machine (R2-601).
 * CREATED→PAYING→SUCCESS/FAILED; REFUNDING→REFUNDED/PARTIAL; offline store confirmation.
 */
@Getter
@RequiredArgsConstructor
public enum PaymentStatus {
    CREATED("已创建", false),
    PAYING("支付中", false),
    SUCCESS("支付成功", true),
    FAILED("支付失败", true),
    CLOSED("已关闭", true),
    REFUNDING("退款中", false),
    REFUNDED("已退款", true),
    PARTIAL_REFUNDED("部分退款", true),
    PREAUTHORIZED("预授权", false);

    private final String displayName;
    private final boolean terminal;

    public boolean canTransitionTo(PaymentStatus target) {
        return switch (this) {
            case CREATED -> target == PAYING || target == CLOSED;
            case PAYING -> target == SUCCESS || target == FAILED || target == CLOSED;
            case SUCCESS -> target == REFUNDING || target == CLOSED;
            case FAILED -> target == PAYING || target == CLOSED;
            case PREAUTHORIZED -> target == PAYING || target == SUCCESS || target == CLOSED;
            case REFUNDING -> target == REFUNDED || target == PARTIAL_REFUNDED || target == SUCCESS;
            default -> false;
        };
    }
}
