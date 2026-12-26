-- OIDC social login one-time state/PKCE storage (idempotent).
CREATE TABLE IF NOT EXISTS social_login_states (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    state VARCHAR(128) NOT NULL,
    nonce VARCHAR(128) NOT NULL,
    code_verifier VARCHAR(256) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    redirect_uri VARCHAR(512) NOT NULL,
    consumed BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at DATETIME(3) NOT NULL,
    created_at DATETIME(3),
    UNIQUE KEY uk_social_login_state (state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
