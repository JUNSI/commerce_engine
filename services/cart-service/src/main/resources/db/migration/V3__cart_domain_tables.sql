-- R1-207: Cart domain V3
-- DO NOT REWRITE: Use expand-contract for future changes.

-- cart_item_services: per-line personalization services
CREATE TABLE IF NOT EXISTS cart_item_services (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    cart_item_id BIGINT NOT NULL,
    service_type VARCHAR(32) NOT NULL,
    service_code VARCHAR(32),
    attributes JSON,
    price DECIMAL(18,2),
    currency CHAR(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_cart_item (cart_item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- cart_custom_line_items: deposits, gift cards, etc.
CREATE TABLE IF NOT EXISTS cart_custom_line_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    cart_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    name VARCHAR(128),
    money JSON,
    quantity INT NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_cart (cart_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- carts: add consents, comments, address snapshots, EDD preference
ALTER TABLE carts
    ADD COLUMN IF NOT EXISTS consents JSON,
    ADD COLUMN IF NOT EXISTS comments TEXT,
    ADD COLUMN IF NOT EXISTS shipping_address_snapshot JSON,
    ADD COLUMN IF NOT EXISTS billing_address_snapshot JSON,
    ADD COLUMN IF NOT EXISTS edd_preference VARCHAR(64);
