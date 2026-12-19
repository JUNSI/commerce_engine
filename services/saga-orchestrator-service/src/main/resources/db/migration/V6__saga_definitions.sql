-- Saga Definition Registry Table (P3)
-- Stores YAML saga definitions for runtime loading and admin-console management

CREATE TABLE IF NOT EXISTS saga_definitions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL UNIQUE,
  saga_name VARCHAR(128),
  description VARCHAR(512),
  yaml_content TEXT NOT NULL,
  version INT DEFAULT 1,
  active BOOLEAN DEFAULT TRUE,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  created_by VARCHAR(64),
  updated_by VARCHAR(64),
  KEY idx_active (active)
) ENGINE=InnoDB;
