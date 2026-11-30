-- Commerce-owned address entity schema, exported from current Hibernate metadata.
-- Empty-catalog contribution only: no inferred customer facts, consent, prices or legacy adoption.
CREATE TABLE addresss (
    country_code VARCHAR(4) NOT NULL,
    is_default BIT NOT NULL,
    latitude DECIMAL(10,8),
    longitude DECIMAL(11,8),
    verified BIT NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    label VARCHAR(16),
    postal_code VARCHAR(16),
    status VARCHAR(16) NOT NULL,
    type VARCHAR(16) NOT NULL,
    address_no VARCHAR(32) NOT NULL,
    phone VARCHAR(32) NOT NULL,
    verification_source VARCHAR(32),
    city VARCHAR(64) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    district VARCHAR(64),
    province VARCHAR(64) NOT NULL,
    recipient_name VARCHAR(64) NOT NULL,
    street VARCHAR(128) NOT NULL,
    detail VARCHAR(256) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE addresss ADD CONSTRAINT uk_addresss_address_no UNIQUE (address_no);
