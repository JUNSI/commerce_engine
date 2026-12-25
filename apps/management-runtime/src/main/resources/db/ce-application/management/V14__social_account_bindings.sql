-- B-11: social account binding registry (openid/unionid/profile consent/unbind).
CREATE TABLE IF NOT EXISTS social_account_bindings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    customer_id VARCHAR(128) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    provider_subject VARCHAR(128) NOT NULL,
    openid VARCHAR(128),
    unionid VARCHAR(128),
    email VARCHAR(256),
    display_name VARCHAR(256),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    profile_consent BOOLEAN NOT NULL DEFAULT TRUE,
    linked_at DATETIME(3),
    unlinked_at DATETIME(3),
    updated_by VARCHAR(128),
    updated_at DATETIME(3),
    UNIQUE KEY uk_social_binding_subject (tenant_id, provider, provider_subject),
    KEY idx_social_binding_customer (tenant_id, customer_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
