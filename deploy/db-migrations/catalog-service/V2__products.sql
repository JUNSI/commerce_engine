CREATE TABLE IF NOT EXISTS products (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sku VARCHAR(64) NOT NULL,
  name VARCHAR(256) NOT NULL,
  category VARCHAR(64),
  brand VARCHAR(64),
  price DECIMAL(18,2),
  description TEXT,
  tags VARCHAR(512),
  status VARCHAR(16) DEFAULT 'ACTIVE',
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_sku (sku),
  INDEX idx_category (category),
  INDEX idx_brand (brand),
  INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
