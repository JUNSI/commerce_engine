-- R1-203: Payment domain V3 tables
-- DO NOT REWRITE: Use expand-contract for future changes.

CREATE TABLE IF NOT EXISTS refunds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    refund_no VARCHAR(32) NOT NULL UNIQUE,
    amount DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL,
    reason VARCHAR(256),
    third_party_refund_id VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reconciliation_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    recon_date DATE NOT NULL,
    channel VARCHAR(32) NOT NULL,
    file_name VARCHAR(256),
    total_count INT NOT NULL DEFAULT 0,
    matched_count INT NOT NULL DEFAULT 0,
    unmatched_count INT NOT NULL DEFAULT 0,
    diff_amount DECIMAL(18,2),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_recon_date (recon_date, channel)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS payment_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    scope_type VARCHAR(16) NOT NULL,
    scope_value VARCHAR(64) NOT NULL,
    method_codes JSON NOT NULL,
    min_amount DECIMAL(18,2),
    max_amount DECIMAL(18,2),
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    priority INT NOT NULL DEFAULT 0,
    effective_from DATETIME(3),
    effective_to DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_scope_method (scope_type, scope_value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- R1-204: Align payments entity columns
ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS order_id BIGINT,
    ADD COLUMN IF NOT EXISTS third_party_trade_no VARCHAR(64),
    ADD COLUMN IF NOT EXISTS expiry_date DATETIME(3),
    ADD COLUMN IF NOT EXISTS capture_type VARCHAR(16),
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(64),
    ADD COLUMN IF NOT EXISTS antifraud_score INT,
    ADD COLUMN IF NOT EXISTS antifraud_decision VARCHAR(16),
    ADD UNIQUE KEY uk_idempotency_key (idempotency_key);
