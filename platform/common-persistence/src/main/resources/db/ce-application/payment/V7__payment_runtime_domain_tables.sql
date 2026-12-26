-- Payment runtime owned tables matching payment domain entities.

CREATE TABLE IF NOT EXISTS payments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_no VARCHAR(64) NOT NULL,
    order_id BIGINT,
    order_no VARCHAR(64),
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payment_method VARCHAR(32),
    paid_at DATETIME(3),
    expired_at DATETIME(3),
    expiry_date DATETIME(3),
    third_party_tx_id VARCHAR(128),
    third_party_trade_no VARCHAR(64),
    channel VARCHAR(32),
    pbl_token VARCHAR(128),
    pbl_url VARCHAR(512),
    installment_plan VARCHAR(128),
    installment_periods INT,
    capture_type VARCHAR(16),
    idempotency_key VARCHAR(64),
    antifraud_score INT,
    antifraud_decision VARCHAR(16),
    metadata VARCHAR(4000),
    parent_id BIGINT,
    is_split TINYINT(1) DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    UNIQUE KEY uk_payment_no (payment_no),
    UNIQUE KEY uk_payment_idempotency (idempotency_key),
    KEY idx_payments_order (order_no),
    KEY idx_payments_status (status, expired_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS refunds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    refund_no VARCHAR(64) NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(32) NOT NULL,
    reason VARCHAR(256),
    third_party_refund_id VARCHAR(128),
    refunded_at DATETIME(3),
    channel VARCHAR(32),
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refunds_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS payment_transactions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    tx_no VARCHAR(64) NOT NULL,
    type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    amount DECIMAL(18,2),
    currency VARCHAR(8),
    gateway_response VARCHAR(512),
    created_at DATETIME(3),
    UNIQUE KEY uk_tx_no (tx_no),
    KEY idx_payment_tx_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS payment_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_code VARCHAR(64),
    country VARCHAR(64),
    channel VARCHAR(32),
    payment_methods VARCHAR(512),
    active TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME(3),
    updated_at DATETIME(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reconciliation_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reconciliation_no VARCHAR(64),
    channel VARCHAR(32),
    order_no VARCHAR(64),
    payment_no VARCHAR(64),
    platform_amount DECIMAL(18,2),
    channel_amount DECIMAL(18,2),
    diff_amount DECIMAL(18,2),
    status VARCHAR(32),
    created_at DATETIME(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
