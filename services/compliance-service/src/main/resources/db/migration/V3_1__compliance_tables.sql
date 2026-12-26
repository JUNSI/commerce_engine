CREATE TABLE compliance_checks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  check_no VARCHAR(32) NOT NULL,
  order_id VARCHAR(64),
  customer_id VARCHAR(64),
  passed BOOLEAN,
  result_json VARCHAR(2000),
  channel VARCHAR(16),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_check_no (check_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE compliance_rules (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  rule_code VARCHAR(32) NOT NULL,
  rule_type VARCHAR(24),
  expression VARCHAR(512),
  severity VARCHAR(16),
  active BOOLEAN DEFAULT TRUE,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_rule_code (rule_code),
  INDEX idx_rule_type (rule_type),
  INDEX idx_rule_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE compliance_blacklist (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  type VARCHAR(16),
  value VARCHAR(128),
  reason VARCHAR(256),
  expiry_at DATETIME(3),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_bl_type (type),
  INDEX idx_bl_value (value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
