-- R1-201: Order domain V3 tables
-- DO NOT REWRITE: Use expand-contract for future changes.

-- order_item_services: per-line services (SFY, ENGRAVING, STRAP, GIFT_WRAP, CASE, REFILL)
CREATE TABLE IF NOT EXISTS order_item_services (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_item_id BIGINT NOT NULL,
    service_type VARCHAR(32) NOT NULL,
    service_code VARCHAR(32),
    attributes JSON,
    price DECIMAL(18,2),
    currency CHAR(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_order_item (order_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_payments: payment splits per order
CREATE TABLE IF NOT EXISTS order_payments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    payment_id BIGINT,
    payment_no VARCHAR(32),
    amount DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL,
    method VARCHAR(32),
    paid_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_status_history: audit trail of status changes
CREATE TABLE IF NOT EXISTS order_status_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    changed_by VARCHAR(64),
    change_reason VARCHAR(256),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order_created (order_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_edits: staged edits before apply
CREATE TABLE IF NOT EXISTS order_edits (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    edit_no VARCHAR(32) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    staged_changes JSON NOT NULL,
    comment VARCHAR(512),
    created_by VARCHAR(64),
    applied_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- order_comments: internal/external comments
CREATE TABLE IF NOT EXISTS order_comments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    comment_type VARCHAR(16) NOT NULL DEFAULT 'INTERNAL',
    content TEXT NOT NULL,
    created_by VARCHAR(64),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- R1-202: Align order_items column names with entity
ALTER TABLE order_items
    CHANGE COLUMN sku sku_id VARCHAR(64) NOT NULL,
    CHANGE COLUMN product_name sku_name_snapshot VARCHAR(256),
    CHANGE COLUMN quantity qty INT NOT NULL,
    CHANGE COLUMN unit_price price_snapshot DECIMAL(18,2),
    CHANGE COLUMN total_price line_total DECIMAL(18,2);
