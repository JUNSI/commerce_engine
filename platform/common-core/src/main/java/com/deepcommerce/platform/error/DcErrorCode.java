package com.deepcommerce.platform.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum DcErrorCode {
    INVALID_REQUEST("DC-COM-001", "Invalid request"),
    NOT_FOUND("DC-COM-002", "Resource not found"),
    CONFLICT("DC-COM-003", "Resource conflict"),
    UNAUTHORIZED("DC-AUTH-001", "Authentication required"),
    FORBIDDEN("DC-AUTH-002", "Permission denied"),
    INTERNAL_ERROR("DC-COM-004", "Internal server error"),
    ORDER_NOT_FOUND("DC-ORD-001", "Order not found"),
    ORDER_STATUS_INVALID("DC-ORD-002", "Invalid order status transition"),
    INVALID_STATE_TRANSITION("DC-ORD-004", "Invalid state transition"),
    CONCURRENT_UPDATE("DC-ORD-005", "Concurrent update conflict"),
    CHECKOUT_REQUOTE_REQUIRED("DC-ORD-006", "Checkout requires a new quote"),
    ORDER_IDEMPOTENT("DC-ORD-003", "Duplicate order request"),
    PAYMENT_FAILED("DC-PAY-001", "Payment processing failed"),
    PAYMENT_NOT_FOUND("DC-PAY-002", "Payment not found"),
    INVENTORY_INSUFFICIENT("DC-INV-001", "Insufficient inventory"),
    INVENTORY_RESERVE_FAILED("DC-INV-002", "Inventory reservation failed"),
    COMPLIANCE_CHECK_FAILED("DC-CMP-001", "Compliance check failed"),
    DETECTION_RISK_REJECT("DC-DET-001", "Risk check rejected"),
    DOWNSTREAM_ERROR("DC-ADP-001", "Downstream adapter error");

    private final String code;
    private final String message;
}
