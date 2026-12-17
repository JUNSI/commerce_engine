-- V4 repairs the standalone service schema after the duplicate V3 migration was removed.
-- Preserve V1, V2 and V3__platform_enhancements checksums.
ALTER TABLE payments
    ADD COLUMN payment_method VARCHAR(255),
    ADD COLUMN paid_at DATETIME(6),
    ADD COLUMN expired_at DATETIME(6),
    ADD COLUMN third_party_tx_id VARCHAR(255),
    ADD COLUMN channel VARCHAR(255),
    ADD COLUMN pbl_token VARCHAR(255),
    ADD COLUMN pbl_url VARCHAR(255),
    ADD COLUMN installment_plan VARCHAR(255),
    ADD COLUMN installment_periods INT,
    ADD COLUMN antifraud_score INT,
    ADD COLUMN metadata VARCHAR(4000),
    ADD COLUMN parent_id BIGINT,
    ADD COLUMN is_split BOOLEAN;

ALTER TABLE payment_transactions
    CHANGE COLUMN sub_no tx_no VARCHAR(64) NOT NULL,
    CHANGE COLUMN txn_type type VARCHAR(32) NOT NULL,
    MODIFY COLUMN status VARCHAR(32) NOT NULL,
    ADD COLUMN currency VARCHAR(8),
    ADD COLUMN gateway_response VARCHAR(512);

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
