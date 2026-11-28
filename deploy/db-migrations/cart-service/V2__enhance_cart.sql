ALTER TABLE carts
  ADD COLUMN cart_no VARCHAR(32) NULL,
  ADD COLUMN type VARCHAR(24),
  ADD COLUMN channel VARCHAR(16),
  ADD COLUMN sub_channel VARCHAR(32),
  ADD COLUMN store VARCHAR(64),
  ADD COLUMN boutique_code VARCHAR(32),
  ADD COLUMN created_by_sales_rep_id VARCHAR(32),
  ADD COLUMN customer_id VARCHAR(64),
  ADD COLUMN customer_external_id VARCHAR(64),
  ADD COLUMN guest BOOLEAN DEFAULT FALSE,
  ADD COLUMN master_cart_id VARCHAR(32),
  ADD COLUMN cart_status VARCHAR(24) DEFAULT 'InPreparation',
  ADD COLUMN currency VARCHAR(8),
  ADD COLUMN payment_id VARCHAR(64),
  ADD COLUMN payment_state VARCHAR(16),
  ADD COLUMN reservation_expiry_date DATETIME(3),
  ADD COLUMN order_reason VARCHAR(32);

UPDATE carts SET cart_no = CONCAT('CRT', LPAD(id, 10, '0')) WHERE cart_no IS NULL;

ALTER TABLE carts MODIFY cart_no VARCHAR(32) NOT NULL;
ALTER TABLE carts ADD UNIQUE KEY uk_cart_no (cart_no);
ALTER TABLE carts ADD INDEX idx_cart_customer (customer_id);
ALTER TABLE carts ADD INDEX idx_cart_master (master_cart_id);
ALTER TABLE carts ADD INDEX idx_cart_status (cart_status);

CREATE TABLE cart_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  cart_id BIGINT NOT NULL,
  line_id VARCHAR(32),
  sku_id VARCHAR(64),
  qty INT,
  transaction_type VARCHAR(24),
  line_status VARCHAR(16) DEFAULT 'Open',
  master_cart_line_id VARCHAR(32),
  checkout_cart_line_id VARCHAR(32),
  reservation_expiry_date DATETIME(3),
  stock_hold_id VARCHAR(32),
  ndsk BOOLEAN DEFAULT FALSE,
  nstk BOOLEAN DEFAULT FALSE,
  parent_line_id VARCHAR(32),
  unit_price_amount VARCHAR(24),
  unit_price_currency VARCHAR(8),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_ci_cart (cart_id),
  INDEX idx_ci_sku (sku_id),
  INDEX idx_ci_status (line_status),
  FOREIGN KEY (cart_id) REFERENCES carts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
