ALTER TABLE customers
  ADD COLUMN customer_no VARCHAR(32) NULL,
  ADD COLUMN email VARCHAR(128),
  ADD COLUMN email_encrypted VARCHAR(256),
  ADD COLUMN mobile VARCHAR(32),
  ADD COLUMN mobile_encrypted VARCHAR(256),
  ADD COLUMN password_hash VARCHAR(256),
  ADD COLUMN name VARCHAR(128),
  ADD COLUMN tier VARCHAR(16) DEFAULT 'STANDARD',
  ADD COLUMN tags VARCHAR(512),
  ADD COLUMN gender VARCHAR(16),
  ADD COLUMN preferred_language VARCHAR(16) DEFAULT 'zh-CN',
  ADD COLUMN status VARCHAR(16) DEFAULT 'ACTIVE';

UPDATE customers SET customer_no = CONCAT('CUST', LPAD(id, 10, '0')) WHERE customer_no IS NULL;

ALTER TABLE customers MODIFY customer_no VARCHAR(32) NOT NULL;
ALTER TABLE customers ADD UNIQUE KEY uk_customer_no (customer_no);
ALTER TABLE customers ADD INDEX idx_cust_email (email);
ALTER TABLE customers ADD INDEX idx_cust_mobile (mobile);
ALTER TABLE customers ADD INDEX idx_cust_tier (tier);

CREATE TABLE customer_addresses (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  customer_id BIGINT NOT NULL,
  label VARCHAR(32),
  name VARCHAR(128),
  phone VARCHAR(32),
  local_first_name VARCHAR(64),
  local_last_name VARCHAR(64),
  district VARCHAR(64),
  region_code VARCHAR(16),
  city VARCHAR(64),
  detail VARCHAR(256),
  latitude DOUBLE,
  longitude DOUBLE,
  boutique_code VARCHAR(32),
  pickup_location_ref VARCHAR(64),
  is_default BOOLEAN DEFAULT FALSE,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_addr_customer (customer_id),
  FOREIGN KEY (customer_id) REFERENCES customers(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE customer_consents (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  customer_id BIGINT NOT NULL,
  type VARCHAR(32),
  granted BOOLEAN,
  channel VARCHAR(32),
  granted_at DATETIME(3),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_cons_customer (customer_id),
  INDEX idx_cons_type (type),
  FOREIGN KEY (customer_id) REFERENCES customers(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE social_bindings (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  customer_id BIGINT NOT NULL,
  channel VARCHAR(32),
  external_id VARCHAR(128),
  bound_at DATETIME(3),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_bind_customer (customer_id),
  INDEX idx_bind_external (external_id),
  FOREIGN KEY (customer_id) REFERENCES customers(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
