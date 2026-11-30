-- Commerce physical model compatibility only; no business seeds or workflow/provider activation.
CREATE TABLE campaigns (
    discount_value DECIMAL(12,2),
    max_discount_amount DECIMAL(12,2),
    min_order_amount DECIMAL(12,2),
    per_customer_limit INTEGER,
    priority INTEGER NOT NULL,
    usage_count INTEGER NOT NULL,
    usage_limit INTEGER,
    created_at DATETIME(6),
    end_at DATETIME(6) NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    start_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(16) NOT NULL,
    discount_type VARCHAR(16),
    status VARCHAR(16) NOT NULL,
    type VARCHAR(16) NOT NULL,
    campaign_no VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    applicable_categories TEXT,
    applicable_skus TEXT,
    customer_segments TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE campaigns ADD CONSTRAINT uk_campaigns_campaign_no UNIQUE (campaign_no);
