-- Guarded Saga definition snapshot and live runtime pointer tables (idempotent).
-- Existing deployments may already have saga_definitions from deploy/db-migrations; CREATE IF NOT EXISTS is a no-op there.

CREATE TABLE IF NOT EXISTS saga_definitions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL,
  saga_name VARCHAR(128),
  description VARCHAR(512),
  yaml_content TEXT NOT NULL,
  version INT DEFAULT 1,
  active BOOLEAN DEFAULT TRUE,
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  created_by VARCHAR(64),
  updated_by VARCHAR(64),
  CONSTRAINT uk_saga_definitions_type UNIQUE (saga_type)
);

CREATE TABLE IF NOT EXISTS saga_definition_versions (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  saga_type VARCHAR(64) NOT NULL,
  version INT NOT NULL,
  status VARCHAR(24) NOT NULL,
  saga_name VARCHAR(128),
  description VARCHAR(512),
  trigger_events VARCHAR(512),
  key_field VARCHAR(128),
  metadata_version VARCHAR(64),
  yaml_content TEXT NOT NULL,
  content_hash VARCHAR(128),
  created_by VARCHAR(255),
  created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  updated_by VARCHAR(255),
  updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP,
  validated_by VARCHAR(255),
  validated_at DATETIME(3),
  approved_by VARCHAR(255),
  approved_at DATETIME(3),
  approval_comment VARCHAR(1024),
  activated_by VARCHAR(255),
  activated_at DATETIME(3),
  superseded_at DATETIME(3),
  rollback_of_version INT,
  CONSTRAINT uk_saga_def_version UNIQUE (saga_type, version),
  KEY idx_saga_def_versions_type_status (saga_type, status)
);
