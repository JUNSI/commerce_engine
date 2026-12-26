CREATE TABLE IF NOT EXISTS service_registry_proposals (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  status VARCHAR(32) NOT NULL,
  yaml_content LONGTEXT NOT NULL,
  content_hash VARCHAR(64),
  base_hash VARCHAR(64),
  change_reason VARCHAR(512) NOT NULL,
  created_by VARCHAR(128) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  reviewed_by VARCHAR(128),
  reviewed_at DATETIME(3),
  review_comment VARCHAR(1024),
  published_by VARCHAR(128),
  published_at DATETIME(3),
  backup_file VARCHAR(256),
  INDEX idx_registry_proposal_status (status),
  INDEX idx_registry_proposal_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
