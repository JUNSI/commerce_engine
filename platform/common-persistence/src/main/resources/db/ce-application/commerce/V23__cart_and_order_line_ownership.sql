-- Cart ownership and additional order line ownership tables

CREATE TABLE IF NOT EXISTS cart_ownership (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    cart_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    customer_id BIGINT,
    session_id VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_cart_ownership_cart_id (cart_id),
    INDEX idx_cart_ownership_tenant (tenant_id)
);
