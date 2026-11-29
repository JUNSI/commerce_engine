-- Commerce-owned relational Product model; empty-table initialization, no inferred product/price data.
CREATE TABLE products (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sku VARCHAR(64) NOT NULL,
    name VARCHAR(256) NOT NULL,
    category VARCHAR(64),
    brand VARCHAR(64),
    price DECIMAL(18,2),
    description TEXT,
    tags VARCHAR(512),
    status VARCHAR(16),
    spu_id VARCHAR(64),
    attributes TEXT,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_products_sku (sku),
    KEY idx_prod_category (category),
    KEY idx_prod_brand (brand),
    KEY idx_prod_status (status),
    KEY idx_prod_spu (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
