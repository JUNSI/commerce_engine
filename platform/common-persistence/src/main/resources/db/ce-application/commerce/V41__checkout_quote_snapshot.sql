-- Append-only Commerce snapshots for quotes issued for a scoped checkout.
CREATE TABLE checkout_quote_snapshot (
    quote_id CHAR(36) NOT NULL,
    cart_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_entity_id VARCHAR(64) NOT NULL,
    principal_key VARBINARY(32) NOT NULL,
    customer_id BIGINT NOT NULL,
    cart_version BIGINT NOT NULL,
    currency CHAR(3) NOT NULL,
    price_source VARCHAR(64) NOT NULL,
    price_version VARCHAR(128) NOT NULL,
    rounding_mode VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    total_amount DECIMAL(18,2) NOT NULL,
    breakdown JSON NOT NULL,
    PRIMARY KEY (quote_id),
    CONSTRAINT chk_checkout_quote_facts CHECK (OCTET_LENGTH(principal_key) = 32 AND cart_version >= 0 AND created_at < expires_at AND total_amount >= 0),
    CONSTRAINT fk_checkout_quote_owner FOREIGN KEY (cart_id)
        REFERENCES cart_ownership (cart_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
