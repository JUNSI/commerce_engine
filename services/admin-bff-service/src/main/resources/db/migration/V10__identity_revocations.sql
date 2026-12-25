-- Identity revocation facts pushed from MyAccess/SCIM; idempotent migration.
CREATE TABLE IF NOT EXISTS revoked_identities (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    subject VARCHAR(128),
    username VARCHAR(128),
    external_id VARCHAR(128),
    tenant_id VARCHAR(64),
    reason VARCHAR(256),
    revoked_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    revoked_by VARCHAR(128),
    KEY idx_revoked_subject (subject),
    KEY idx_revoked_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
