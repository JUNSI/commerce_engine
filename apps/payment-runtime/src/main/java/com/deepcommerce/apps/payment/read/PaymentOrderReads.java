package com.deepcommerce.apps.payment.read;

import com.deepcommerce.common.web.dto.OrderPaymentViews;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.ownership.PaymentOwnershipRepository;
import com.deepcommerce.payment.domain.ownership.RefundOwnershipRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
class PaymentOrderReads {
    private static final PageRequest LIMIT = PageRequest.of(0, OrderPaymentViews.MAX_ROWS + 1);
    private final PaymentOwnershipRepository payments;
    private final RefundOwnershipRepository refunds;

    PaymentOrderReads(PaymentOwnershipRepository payments, RefundOwnershipRepository refunds) {
        this.payments = payments;
        this.refunds = refunds;
    }

    @Transactional(readOnly = true)
    public OrderPaymentViews.Snapshot read(TransactionScope scope, long orderId, String orderNumber) {
        var tenant = scope.tenantId().value();
        var maison = scope.maisonId().value();
        var market = scope.marketId().value();
        var seller = scope.sellingLegalEntityId().value();
        var paymentRows = payments.readOrderPayments(orderId, orderNumber, tenant, maison, market, seller, LIMIT.getPageSize());
        requireBounded(paymentRows);
        var refundRows = paymentRows.isEmpty() ? List.<Refund>of() : refunds.readOrderRefunds(
                paymentRows.stream().map(Payment::getId).toList(), tenant, maison, market, seller, LIMIT);
        requireBounded(refundRows);
        return new OrderPaymentViews.Snapshot(scope, orderId, orderNumber,
                paymentRows.stream().map(PaymentOrderReads::payment).toList(),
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
