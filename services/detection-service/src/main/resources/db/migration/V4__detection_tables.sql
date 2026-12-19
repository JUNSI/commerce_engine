CREATE TABLE risk_checks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  check_no VARCHAR(32) NOT NULL,
  order_id VARCHAR(64),
  customer_id VARCHAR(64),
  risk_score INT,
  decision VARCHAR(16),
  triggered_rules_json VARCHAR(2000),
  device_trust_level VARCHAR(16),
  channel VARCHAR(16),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_det_check_no (check_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE detection_rules (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(128),
  condition_expr VARCHAR(512),
  action VARCHAR(16),
  score INT,
  priority INT DEFAULT 100,
  active BOOLEAN DEFAULT TRUE,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_dr_active (active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE device_fingerprints (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  fingerprint VARCHAR(256),
  user_agent VARCHAR(512),
  screen_resolution VARCHAR(32),
  trust_level VARCHAR(16),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_fp_hash (fingerprint)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE detection_whitelists (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  type VARCHAR(16),
  value VARCHAR(128),
  reason VARCHAR(256),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  version BIGINT NOT NULL DEFAULT 0,
  INDEX idx_wl_type (type),
  INDEX idx_wl_value (value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
