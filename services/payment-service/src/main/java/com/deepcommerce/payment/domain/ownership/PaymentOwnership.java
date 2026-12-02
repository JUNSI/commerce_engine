package com.deepcommerce.payment.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "payment_ownership")
public class PaymentOwnership {
    @Id
    @Column(name = "payment_id", updatable = false)
    private Long paymentId;

    @Column(name = "payment_no", nullable = false, updatable = false)
    private String paymentNo;

    @Column(name = "tenant_id", nullable = false, length = 64, updatable = false)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64, updatable = false)
    private String maisonId;

    @Column(name = "market_id", nullable = false, length = 64, updatable = false)
    private String marketId;

    @Column(name = "selling_legal_entity_id", nullable = false, length = 64, updatable = false)
    private String sellingLegalEntityId;

    @Column(name = "merchant_id", nullable = false, length = 64, updatable = false)
    private String merchantId;

    @Version
    private Long version;

    protected PaymentOwnership() {
    }

    public PaymentOwnership(Long paymentId, String paymentNo, TransactionScope scope, PaymentMerchantId merchant) {
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId");
        this.paymentNo = Objects.requireNonNull(paymentNo, "paymentNo");
        tenantId = scope.tenantId().value();
        maisonId = scope.maisonId().value();
        marketId = scope.marketId().value();
        sellingLegalEntityId = scope.sellingLegalEntityId().value();
        merchantId = merchant.value();
    }

    Long paymentId() {
        return paymentId;
    }

    String tenantId() {
        return tenantId;
    }

    public PaymentMerchantId merchant() {
        return new PaymentMerchantId(merchantId);
    }
}
