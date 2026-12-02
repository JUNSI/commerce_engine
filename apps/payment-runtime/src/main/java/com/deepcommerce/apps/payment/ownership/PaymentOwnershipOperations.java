package com.deepcommerce.apps.payment.ownership;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.ownership.PaymentMerchantId;
import com.deepcommerce.payment.domain.ownership.PaymentOwnership;
import com.deepcommerce.payment.domain.ownership.PaymentOwnershipRepository;
import com.deepcommerce.payment.domain.ownership.RefundOwnership;
import com.deepcommerce.payment.domain.ownership.RefundOwnershipRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.apps.payment.ownership.PaymentMerchantAssignments.Assignment;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records payment and refund scope after their owning commands validate the transaction. */
@Service
public class PaymentOwnershipOperations {
    private final ObjectProvider<PaymentMerchantAssignments> assignments;
    private final PaymentRepository payments;
    private final PaymentOwnershipRepository paymentOwnership;
    private final RefundRepository refunds;
    private final RefundOwnershipRepository refundOwnership;

    public PaymentOwnershipOperations(ObjectProvider<PaymentMerchantAssignments> assignments, PaymentRepository payments,
            PaymentOwnershipRepository paymentOwnership, RefundRepository refunds,
            RefundOwnershipRepository refundOwnership) {
        this.assignments = assignments;
        this.payments = payments;
        this.paymentOwnership = paymentOwnership;
        this.refunds = refunds;
        this.refundOwnership = refundOwnership;
    }

    @Transactional
    public Payment saveNewPayment(TenantId authenticatedTenant, TransactionScope scope, PaymentMerchantId merchantId,
            Payment payment) {
        requireTenant(authenticatedTenant, scope);
        var source = assignments.getIfAvailable();
        if (source == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var activeAssignments = source.activeSnapshot()
                .orElseThrow(() -> new DcException(DcErrorCode.INTERNAL_ERROR, true));
        if (merchantId == null || !activeAssignments.contains(new Assignment(scope, merchantId))) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (payment.getId() != null || payment.getVersion() != null) {
            throw new IllegalArgumentException("An ownership snapshot can only be written with a new payment");
        }

        Payment saved = payments.save(payment);
        paymentOwnership.save(new PaymentOwnership(saved.getId(), saved.getPaymentNo(), scope, merchantId));
        return saved;
    }

    @Transactional
    public Refund saveNewRefund(TenantId authenticatedTenant, TransactionScope scope, Refund refund) {
        requireTenant(authenticatedTenant, scope);
        if (refund.getId() != null || refund.getVersion() != null || refund.getPaymentId() == null) {
            throw new IllegalArgumentException("A new refund requires its original payment ID");
        }
        var original = paymentOwnership.findOwnedPayment(refund.getPaymentId(), scope)
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND));

        Refund saved = refunds.save(refund);
        refundOwnership.save(new RefundOwnership(saved.getId(), saved.getRefundNo(), original));
        return saved;
    }

    @Transactional(readOnly = true)
    public Payment findPaymentByNumber(TenantId authenticatedTenant, TransactionScope scope, String number) {
        requireTenant(authenticatedTenant, scope);
        return paymentOwnership.findOwnedPaymentByNumber(number, scope)
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Refund findRefundByNumber(TenantId authenticatedTenant, TransactionScope scope, String number) {
        requireTenant(authenticatedTenant, scope);
        return refundOwnership.findOwnedRefundByNumber(number, scope)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<Payment> pagePayments(TenantId authenticatedTenant, TransactionScope scope, Pageable page) {
        requireTenant(authenticatedTenant, scope);
        return paymentOwnership.pageOwnedPayments(scope, page);
    }

    @Transactional(readOnly = true)
    public Page<Refund> pageRefunds(TenantId authenticatedTenant, TransactionScope scope, Pageable page) {
        requireTenant(authenticatedTenant, scope);
        return refundOwnership.pageOwnedRefunds(scope, page);
    }

    private void requireTenant(TenantId authenticatedTenant, TransactionScope scope) {
        if (scope == null || !scope.tenantId().equals(authenticatedTenant)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }
}
