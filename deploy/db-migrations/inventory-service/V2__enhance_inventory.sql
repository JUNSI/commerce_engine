CREATE TABLE IF NOT EXISTS reservations (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  reservation_no VARCHAR(32) NOT NULL,
  sku VARCHAR(64) NOT NULL,
  quantity INT NOT NULL,
  source VARCHAR(32),
  order_id VARCHAR(64),
  status VARCHAR(16) NOT NULL,
  expire_at DATETIME(3),
  reason VARCHAR(256),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_reservation_no (reservation_no),
  INDEX idx_res_sku (sku),
  INDEX idx_res_status (status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS back_in_stock_registrations (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sku VARCHAR(64) NOT NULL,
  customer_external_id VARCHAR(64),
  email VARCHAR(128),
  status VARCHAR(16) NOT NULL,
  channel VARCHAR(32),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_bis_sku (sku),
  INDEX idx_bis_customer (customer_external_id)
) ENGINE=InnoDB;
