-- Standalone admin_bff_db only. Keep the deployed V2 projection and precision.
CREATE TABLE IF NOT EXISTS orders (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_no VARCHAR(64) NOT NULL UNIQUE,
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  customer_id BIGINT,
  total_amount DECIMAL(19,4),
  currency VARCHAR(8) DEFAULT 'CNY',
  channel VARCHAR(32),
  cancel_reason VARCHAR(512),
  risk_decision VARCHAR(32),
  risk_reason VARCHAR(512),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  KEY idx_status (status),
  KEY idx_customer (customer_id),
  KEY idx_order_no (order_no)
) ENGINE=InnoDB;
