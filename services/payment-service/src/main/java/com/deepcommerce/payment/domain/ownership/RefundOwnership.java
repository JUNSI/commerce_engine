package com.deepcommerce.payment.domain.ownership;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "refund_ownership")
public class RefundOwnership {
    @Id
    @Column(name = "refund_id", updatable = false)
    private Long refundId;

    @Column(name = "original_payment_id", nullable = false, updatable = false)
    private Long originalPaymentId;

    @Version
    private Long version;

    protected RefundOwnership() {
    }

    public RefundOwnership(Long refundId, PaymentOwnership originalPayment) {
        this.refundId = Objects.requireNonNull(refundId, "refundId");
        this.originalPaymentId = originalPayment.paymentId();
    }
}
