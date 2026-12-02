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

    @Column(name = "refund_no", nullable = false, updatable = false)
    private String refundNo;

    @Column(name = "original_payment_id", nullable = false, updatable = false)
    private Long originalPaymentId;

    @Column(name = "tenant_id", nullable = false, length = 64, updatable = false)
    private String tenantId;

    @Version
    private Long version;

    protected RefundOwnership() {
    }

    public RefundOwnership(Long refundId, String refundNo, PaymentOwnership originalPayment) {
        this.refundId = Objects.requireNonNull(refundId, "refundId");
        this.refundNo = Objects.requireNonNull(refundNo, "refundNo");
        this.originalPaymentId = originalPayment.paymentId();
        this.tenantId = originalPayment.tenantId();
    }
}
