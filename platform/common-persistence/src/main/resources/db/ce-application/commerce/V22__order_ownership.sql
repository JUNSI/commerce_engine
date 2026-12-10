-- Order ownership tables (sidecar pattern)
-- Records ownership without modifying existing order tables

CREATE TABLE IF NOT EXISTS order_ownership (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64),
    market_id VARCHAR(64),
    selling_entity_id VARCHAR(64),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_order_ownership_order_id (order_id),
    INDEX idx_order_ownership_tenant (tenant_id)
);

CREATE TABLE IF NOT EXISTS order_line_stock_snapshot (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    order_line_id BIGINT NOT NULL,
    sku VARCHAR(64) NOT NULL,
    reserved_quantity INT NOT NULL DEFAULT 0,
    warehouse_id VARCHAR(64),
    snapshot_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_olss_order (order_id)
);
