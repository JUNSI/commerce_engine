-- Commerce-owned delivery entity schema, exported from current Hibernate metadata.
-- Empty-catalog contribution only: no inferred customer facts, consent, prices or legacy adoption.
CREATE TABLE deliverys (
    base_fee DECIMAL(12,2) NOT NULL,
    cod_supported BIT NOT NULL,
    country_code VARCHAR(4) NOT NULL,
    estimated_days_max INTEGER,
    estimated_days_min INTEGER,
    express BIT NOT NULL,
    free_threshold DECIMAL(12,2),
    max_weight_kg DECIMAL(8,2),
    pickup_supported BIT NOT NULL,
    sort_order INTEGER NOT NULL,
    weight_fee_rate DECIMAL(12,4) NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    status VARCHAR(16) NOT NULL,
    type VARCHAR(16) NOT NULL,
    method_code VARCHAR(32) NOT NULL,
    provider VARCHAR(32) NOT NULL,
    name VARCHAR(64) NOT NULL,
    description VARCHAR(256),
    region_codes VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE deliverys ADD CONSTRAINT uk_deliverys_method_code UNIQUE (method_code);
