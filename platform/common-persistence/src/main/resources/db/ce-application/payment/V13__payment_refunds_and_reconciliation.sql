-- Payment Runtime owned refund workflow (RMA -> refund execution) and runtime reconciliation records.

CREATE TABLE IF NOT EXISTS payment_refunds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    refund_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    intent_no VARCHAR(64) NOT NULL,
    payment_no VARCHAR(64) NOT NULL,
    payment_id BIGINT,
    order_no VARCHAR(64),
    rma_no VARCHAR(64),
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(24) NOT NULL,
    reason VARCHAR(512),
    channel VARCHAR(32),
    payment_method VARCHAR(32),
    provider VARCHAR(64),
    provider_reference VARCHAR(128),
    simulated TINYINT(1) NOT NULL DEFAULT 1,
    idempotency_key VARCHAR(128),
    request_hash VARCHAR(64),
    failure_reason VARCHAR(512),
    allowed_actions VARCHAR(256),
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_payment_refund_no (refund_no),
    UNIQUE KEY uk_payment_refund_idem (tenant_id, idempotency_key),
    KEY idx_payment_refund_intent (tenant_id, intent_no),
    KEY idx_payment_refund_order (tenant_id, order_no),
    KEY idx_payment_refund_rma (tenant_id, rma_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Runtime reconciliation records reuse the payment-owned table; external channel statement rows are
-- matched against payment/refund facts and never fabricated in admin-bff.
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS adapter_vendor VARCHAR(64);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS refund_no VARCHAR(64);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS currency VARCHAR(8);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS statement_ref VARCHAR(128);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS match_type VARCHAR(16);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS remark VARCHAR(512);
ALTER TABLE reconciliation_records ADD COLUMN IF NOT EXISTS updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3);
