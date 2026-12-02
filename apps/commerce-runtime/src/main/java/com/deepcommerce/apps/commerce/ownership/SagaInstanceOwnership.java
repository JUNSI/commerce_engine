package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "saga_instance_ownership")
class SagaInstanceOwnership {
    @Id
    @Column(name = "saga_instance_id", updatable = false)
    private Long instanceId;

    @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
    private String tenantId;

    @Column(name = "maison_id", length = 64, nullable = false, updatable = false)
    private String maisonId;

    @Column(name = "market_id", length = 64, nullable = false, updatable = false)
    private String marketId;

    @Column(name = "selling_legal_entity_id", length = 64, nullable = false, updatable = false)
    private String sellingLegalEntityId;

    @Version
    private Long version;

    protected SagaInstanceOwnership() {
    }

    SagaInstanceOwnership(long instanceId, TransactionScope scope) {
        this.instanceId = instanceId;
        tenantId = scope.tenantId().value();
        maisonId = scope.maisonId().value();
        marketId = scope.marketId().value();
        sellingLegalEntityId = scope.sellingLegalEntityId().value();
    }
}
