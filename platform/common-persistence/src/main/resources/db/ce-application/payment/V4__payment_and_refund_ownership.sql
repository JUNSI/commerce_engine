-- A refund keeps the original payment's immutable merchant and selling scope.
-- Historical rows remain unresolved until explicitly attributed with evidence.
CREATE TABLE payment_ownership (
    payment_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (payment_id),
    CONSTRAINT fk_payment_ownership_payment FOREIGN KEY (payment_id) REFERENCES payments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

ALTER TABLE refunds ADD CONSTRAINT uk_refund_id_payment UNIQUE (id, payment_id);

CREATE TABLE refund_ownership (
    refund_id BIGINT NOT NULL,
    original_payment_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (refund_id),
    CONSTRAINT fk_refund_ownership_original_refund FOREIGN KEY (refund_id, original_payment_id)
        REFERENCES refunds(id, payment_id),
    CONSTRAINT fk_refund_ownership_original_payment FOREIGN KEY (original_payment_id)
        REFERENCES payment_ownership(payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
