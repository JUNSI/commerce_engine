-- R2-501/502/503 Order state machine + conditional update + idempotency

-- Add version column for optimistic locking (R2-502)
ALTER TABLE orders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Idempotency table for order creation (R2-503)
CREATE TABLE IF NOT EXISTS order_idempotency (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    biz_key VARCHAR(128) NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    order_id BIGINT NOT NULL,
    request_hash VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_oi_biz_key (biz_key),
    KEY idx_oi_biz_key (biz_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Order creation idempotency records';
