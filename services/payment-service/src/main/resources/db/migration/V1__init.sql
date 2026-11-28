CREATE TABLE IF NOT EXISTS payments (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  payment_no VARCHAR(32) NOT NULL,
  order_id BIGINT NOT NULL,
  provider VARCHAR(32),
  method VARCHAR(32),
  capture_type VARCHAR(16) DEFAULT 'AUTO',
  status VARCHAR(24) NOT NULL,
  amount DECIMAL(18,2),
  currency CHAR(3),
  third_party_trade_no VARCHAR(64),
  idempotency_key VARCHAR(64),
  integration_type VARCHAR(16),
  payment_link VARCHAR(512),
  expiry_date DATETIME(3),
  antifraud_decision VARCHAR(16),
  antifraud_provider VARCHAR(32),
  manual_accept TINYINT(1),
  version BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  UNIQUE KEY uk_payment_no (payment_no),
  UNIQUE KEY uk_tptn (third_party_trade_no),
  UNIQUE KEY uk_idem (idempotency_key),
  KEY idx_order (order_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payment_transactions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  payment_id BIGINT NOT NULL,
  sub_no VARCHAR(40) NOT NULL,
  txn_type VARCHAR(16) NOT NULL,
  status VARCHAR(24),
  amount DECIMAL(18,2),
  provider_txn_id VARCHAR(64),
  occurred_at DATETIME(3),
  UNIQUE KEY uk_sub (sub_no),
  KEY idx_payment (payment_id)
) ENGINE=InnoDB;
