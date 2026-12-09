package com.deepcommerce.common.web.dto;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Private response from the Payment owner for one Commerce order. */
public final class OrderPaymentViews {
    public static final String INTERNAL_ROOT = "/internal/payment";
    public static final String ORDER_PATH = "/order-payments";
    public static final String INTERNAL_PATH = INTERNAL_ROOT + ORDER_PATH;
    public static final String CONTRACT_HEADER = "X-CE-Order-Payments";
    public static final String CONTRACT_VERSION = "v1";
    public static final int MAX_ROWS = 200;

    private OrderPaymentViews() {}

    public record Snapshot(TransactionScope scope, long orderId, String orderNumber,
                           List<Payment> payments, List<Refund> refunds) {}

    public record Payment(Long id, String paymentNumber, Long orderId, String orderNumber, BigDecimal amount,
                          String currency, String status, LocalDateTime paidAt) {}

    public record Refund(Long id, String refundNumber, Long paymentId, BigDecimal amount, String currency,
                         String status, LocalDateTime refundedAt) {}
}
