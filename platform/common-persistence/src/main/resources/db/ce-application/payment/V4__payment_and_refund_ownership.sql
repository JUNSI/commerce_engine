-- Payment and refund ownership tables

CREATE TABLE IF NOT EXISTS payment_ownership (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    payment_id BIGINT NOT NULL,
    payment_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    merchant_id VARCHAR(64),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_payment_ownership_payment (payment_id),
    INDEX idx_payment_ownership_tenant (tenant_id)
);

CREATE TABLE IF NOT EXISTS refund_ownership (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    refund_id BIGINT NOT NULL,
    refund_no VARCHAR(64) NOT NULL,
    payment_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_refund_ownership_refund (refund_id),
    INDEX idx_refund_ownership_tenant (tenant_id)
);
