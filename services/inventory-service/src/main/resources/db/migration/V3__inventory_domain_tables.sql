-- R1-205: Inventory domain V3
-- DO NOT REWRITE: Use expand-contract for future changes.

-- Expand stock table: add channel_id, confirmed column; unify UK
ALTER TABLE stock
    ADD COLUMN IF NOT EXISTS channel_id VARCHAR(32) NOT NULL DEFAULT 'DEFAULT',
    ADD COLUMN IF NOT EXISTS confirmed INT NOT NULL DEFAULT 0,
    DROP INDEX IF EXISTS sku,
    ADD UNIQUE KEY uk_sku_channel (sku, channel_id);

-- Rename columns to align with entity / DA-01
ALTER TABLE stock
    CHANGE COLUMN available_qty available INT NOT NULL DEFAULT 0,
    CHANGE COLUMN reserved_qty reserved INT NOT NULL DEFAULT 0,
    CHANGE COLUMN locked_qty confirmed INT NOT NULL DEFAULT 0;

-- reservation_log: reservation lifecycle tracking
CREATE TABLE IF NOT EXISTS reservation_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservation_no VARCHAR(32) NOT NULL UNIQUE,
    sku_id VARCHAR(64) NOT NULL,
    channel_id VARCHAR(32) NOT NULL DEFAULT 'DEFAULT',
    quantity INT NOT NULL,
    state VARCHAR(16) NOT NULL,
    source VARCHAR(32) NOT NULL,
    hold_id VARCHAR(64),
    saga_id VARCHAR(64),
    order_id BIGINT,
    ttl_seconds INT,
    ttl_extended_at DATETIME(3),
    expired_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_sku_channel (sku_id, channel_id),
    KEY idx_state (state),
    KEY idx_saga (saga_id),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
