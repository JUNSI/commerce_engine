CREATE TABLE IF NOT EXISTS saga_instances (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL,
  saga_key VARCHAR(128) NOT NULL,
  status VARCHAR(32) NOT NULL,
  current_step INT DEFAULT 0,
  payload JSON,
  locked_by VARCHAR(64),
  locked_at DATETIME(3),
  created_at DATETIME(3),
  updated_at DATETIME(3),
  UNIQUE KEY uk_saga_key (saga_type, saga_key)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS saga_steps (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_instance_id BIGINT NOT NULL,
  step_name VARCHAR(64) NOT NULL,
  step_index INT NOT NULL,
  status VARCHAR(32) NOT NULL,
  input JSON,
  output JSON,
  error_message VARCHAR(512),
  started_at DATETIME(3),
  completed_at DATETIME(3),
  KEY idx_saga (saga_instance_id)
) ENGINE=InnoDB;
