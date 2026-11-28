CREATE TABLE IF NOT EXISTS admin_audit_logs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  entity_type VARCHAR(64) NOT NULL,
  entity_id VARCHAR(128) NOT NULL,
  action VARCHAR(64) NOT NULL,
  operator VARCHAR(128),
  operator_id VARCHAR(64),
  before_snapshot TEXT,
  after_snapshot TEXT,
  ip_address VARCHAR(64),
  user_agent VARCHAR(512),
  request_path VARCHAR(512),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_audit_entity (entity_type, entity_id),
  INDEX idx_audit_operator (operator),
  INDEX idx_audit_created (created_at)
) ENGINE=InnoDB;
