-- P0-11 partial checkout traceability link table and standalone schema reconciliation (additive, idempotent).

-- Fix legacy standalone carts table (V1 only created a minimal table).
ALTER TABLE carts ADD COLUMN IF NOT EXISTS cart_no VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS type VARCHAR(24);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS channel VARCHAR(16);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS sub_channel VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS store VARCHAR(64);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS boutique_code VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS created_by_sales_rep_id VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS customer_id VARCHAR(64);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS customer_external_id VARCHAR(64);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS guest BOOLEAN;
ALTER TABLE carts ADD COLUMN IF NOT EXISTS master_cart_id VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS cart_status VARCHAR(24);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS currency VARCHAR(8);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS payment_id VARCHAR(64);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS payment_state VARCHAR(16);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS reservation_expiry_date DATETIME(3);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS order_reason VARCHAR(32);
ALTER TABLE carts ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS cart_ownership (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    cart_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    customer_id BIGINT,
    session_id VARCHAR(255),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_cart_ownership_cart_id (cart_id),
    KEY idx_cart_ownership_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS cart_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    cart_id BIGINT NOT NULL,
    line_id VARCHAR(32),
    sku_id VARCHAR(64),
    qty INT,
    transaction_type VARCHAR(24),
    line_status VARCHAR(16),
    master_cart_line_id VARCHAR(32),
    checkout_cart_line_id VARCHAR(32),
    reservation_expiry_date DATETIME(3),
    stock_hold_id VARCHAR(32),
    ndsk BOOLEAN,
    nstk BOOLEAN,
    parent_line_id VARCHAR(32),
    unit_price_amount VARCHAR(24),
    unit_price_currency VARCHAR(8),
    vas_services TEXT,
    price_breakdown TEXT,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    KEY idx_ci_cart (cart_id),
    KEY idx_ci_sku (sku_id),
    KEY idx_ci_status (line_status),
    CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS cart_line_links (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    master_cart_id VARCHAR(32) NOT NULL,
    master_line_id VARCHAR(32) NOT NULL,
    checkout_cart_id VARCHAR(32) NOT NULL,
    checkout_line_id VARCHAR(32) NOT NULL,
    qty INT NOT NULL,
    checkout_cart_db_id BIGINT,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_cart_link_master (master_cart_id, master_line_id),
    KEY idx_cart_link_checkout (checkout_cart_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
