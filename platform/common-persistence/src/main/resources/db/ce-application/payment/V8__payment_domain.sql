-- Adapted from fd5d7d9c Payment V2 for main after V4. No legacy table adoption.
CREATE TABLE IF NOT EXISTS payments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_no VARCHAR(255) NOT NULL,
    order_id BIGINT,
    order_no VARCHAR(255),
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(255) NOT NULL,
    payment_method VARCHAR(255),
    paid_at DATETIME(6),
    expired_at DATETIME(6),
    expiry_date DATETIME(6),
    third_party_tx_id VARCHAR(255),
    third_party_trade_no VARCHAR(255),
    channel VARCHAR(255),
    pbl_token VARCHAR(255),
    pbl_url VARCHAR(255),
    installment_plan VARCHAR(255),
    installment_periods INT,
    capture_type VARCHAR(16),
    idempotency_key VARCHAR(64),
    antifraud_score INT,
    antifraud_decision VARCHAR(16),
    metadata VARCHAR(4000),
    parent_id BIGINT,
    is_split BOOLEAN,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_payment_no (payment_no),
    UNIQUE KEY uk_payment_idempotency_key (idempotency_key),
    KEY idx_payment_order_no (order_no),
    KEY idx_payment_expiration (status, expired_at),
    KEY idx_payment_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS refunds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    refund_no VARCHAR(255) NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(255) NOT NULL,
    reason VARCHAR(255),
    third_party_refund_id VARCHAR(255),
    refunded_at DATETIME(6),
    channel VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refund_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS payment_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_code VARCHAR(255),
    country VARCHAR(255),
    channel VARCHAR(255),
    payment_methods VARCHAR(255),
    active BOOLEAN NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reconciliation_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reconciliation_no VARCHAR(255),
    channel VARCHAR(255),
    order_no VARCHAR(255),
    payment_no VARCHAR(255),
    platform_amount DECIMAL(18,2),
    channel_amount DECIMAL(18,2),
    diff_amount DECIMAL(18,2),
    status VARCHAR(255),
    created_at DATETIME(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- main PaymentTransaction uses tx_no and type, unlike the historical service-local schema.
CREATE TABLE IF NOT EXISTS payment_transactions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    tx_no VARCHAR(64) NOT NULL,
    type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    amount DECIMAL(18,2),
    currency VARCHAR(8),
    gateway_response VARCHAR(512),
    created_at DATETIME(6),
    UNIQUE KEY uk_payment_transaction_no (tx_no),
    KEY idx_transaction_payment_time (payment_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
