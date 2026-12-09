package com.deepcommerce.apps.payment.read;

import com.deepcommerce.common.web.dto.OrderPaymentViews;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.ownership.RefundOwnershipRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
class PaymentOrderReads {
    private static final PageRequest LIMIT = PageRequest.of(0, OrderPaymentViews.MAX_ROWS + 1);
    private static final String ORDER_PAYMENTS = """
            SELECT p.id, p.payment_no, p.order_id, p.order_no, p.amount, p.currency, p.status, p.paid_at
            FROM payments p JOIN payment_ownership owned ON p.id = owned.payment_id
            WHERE owned.tenant_id = ? AND owned.maison_id = ? AND owned.market_id = ? AND owned.selling_legal_entity_id = ?
              AND p.order_id = ? AND p.order_no = ? AND p.order_no COLLATE utf8mb4_0900_bin = ?
            ORDER BY p.id LIMIT ?
            """;
    private final JdbcTemplate jdbc;
    private final RefundOwnershipRepository refunds;

    PaymentOrderReads(JdbcTemplate jdbc, RefundOwnershipRepository refunds) {
        this.jdbc = jdbc;
        this.refunds = refunds;
    }

    @Transactional(readOnly = true)
    public OrderPaymentViews.Snapshot read(TransactionScope scope, long orderId, String orderNumber) {
        var tenant = scope.tenantId().value();
        var maison = scope.maisonId().value();
        var market = scope.marketId().value();
        var seller = scope.sellingLegalEntityId().value();
        var paymentRows = jdbc.query(ORDER_PAYMENTS, (row, index) -> new OrderPaymentViews.Payment(
                        row.getLong("id"), row.getString("payment_no"), row.getLong("order_id"), row.getString("order_no"),
                        row.getBigDecimal("amount"), row.getString("currency"), row.getString("status"),
                        row.getObject("paid_at", LocalDateTime.class)),
                tenant, maison, market, seller, orderId, orderNumber, orderNumber, LIMIT.getPageSize());
        requireBounded(paymentRows);
        var refundRows = paymentRows.isEmpty() ? List.<Refund>of() : refunds.readOrderRefunds(
                paymentRows.stream().map(OrderPaymentViews.Payment::id).toList(), tenant, maison, market, seller, LIMIT);
        requireBounded(refundRows);
        return new OrderPaymentViews.Snapshot(scope, orderId, orderNumber, paymentRows,
                refundRows.stream().map(PaymentOrderReads::refund).toList());
    }

    private static void requireBounded(List<?> rows) {
        if (rows.size() > OrderPaymentViews.MAX_ROWS) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
    }

    static OrderPaymentViews.Payment payment(Payment row) {
        return new OrderPaymentViews.Payment(row.getId(), row.getPaymentNo(), row.getOrderId(), row.getOrderNo(), row.getAmount(),
                row.getCurrency(), row.getStatus(), row.getPaidAt());
    }

    static OrderPaymentViews.Refund refund(Refund row) {
        return new OrderPaymentViews.Refund(row.getId(), row.getRefundNo(), row.getPaymentId(), row.getAmount(), row.getCurrency(),
                row.getStatus(), row.getRefundedAt());
    }
}
