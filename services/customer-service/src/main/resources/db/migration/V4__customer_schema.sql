-- Preserve V1 status and audit columns. Expand using Commerce V38 and standalone PII indexes.
ALTER TABLE customers
    ADD COLUMN version BIGINT NOT NULL default 0,
    ADD COLUMN gender VARCHAR(16),
    ADD COLUMN preferred_language VARCHAR(16),
    ADD COLUMN tier VARCHAR(16),
    ADD COLUMN customer_no VARCHAR(32) NOT NULL,
    ADD COLUMN mobile VARCHAR(32),
    ADD COLUMN email_hash VARCHAR(64),
    ADD COLUMN phone_hash VARCHAR(64),
    ADD COLUMN email VARCHAR(128),
    ADD COLUMN name VARCHAR(128),
    ADD COLUMN email_encrypted VARCHAR(256),
    ADD COLUMN mobile_encrypted VARCHAR(256),
    ADD COLUMN name_pinyin VARCHAR(256),
    ADD COLUMN password_hash VARCHAR(256),
    ADD COLUMN name_enc VARCHAR(512),
    ADD COLUMN phone_enc VARCHAR(512),
    ADD COLUMN tags VARCHAR(512);

CREATE TABLE customer_addresses (
    is_default BIT,
    latitude FLOAT(53),
    longitude FLOAT(53),
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    region_code VARCHAR(16),
    boutique_code VARCHAR(32),
    label VARCHAR(32),
    phone VARCHAR(32),
    city VARCHAR(64),
    district VARCHAR(64),
    local_first_name VARCHAR(64),
    local_last_name VARCHAR(64),
    pickup_location_ref VARCHAR(64),
    name VARCHAR(128),
    detail VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE customer_consents (
    granted BIT,
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    granted_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    channel VARCHAR(32),
    type VARCHAR(32),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE customer_pii_records (
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    retention_until DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    consent_version VARCHAR(16),
    customer_no VARCHAR(32) NOT NULL,
    email_hash VARCHAR(64),
    mobile_hash VARCHAR(64),
    vault_ref VARCHAR(128),
    email_encrypted VARCHAR(512),
    id_card_encrypted VARCHAR(512),
    mobile_encrypted VARCHAR(512),
    name_encrypted VARCHAR(512),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE social_bindings (
    bound_at DATETIME(6),
    created_at DATETIME(6),
    customer_id BIGINT NOT NULL,
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL default 0,
    channel VARCHAR(32),
    external_id VARCHAR(128),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_addr_customer on customer_addresses (customer_id);
CREATE INDEX idx_cons_customer on customer_consents (customer_id);
CREATE INDEX idx_cons_type on customer_consents (type);
ALTER TABLE customer_pii_records ADD CONSTRAINT uk_customer_pii_customer_id UNIQUE (customer_id);
CREATE INDEX idx_cust_email on customers (email);
CREATE INDEX idx_cust_mobile on customers (mobile);
CREATE INDEX idx_cust_tier on customers (tier);
ALTER TABLE customers ADD CONSTRAINT uk_customers_customer_no UNIQUE (customer_no);
ALTER TABLE customers ADD CONSTRAINT uk_phone_hash UNIQUE (phone_hash);
CREATE INDEX idx_bind_customer on social_bindings (customer_id);
CREATE INDEX idx_bind_external on social_bindings (external_id);
ALTER TABLE customer_addresses ADD CONSTRAINT fk_customer_addresses_customer FOREIGN KEY (customer_id) REFERENCES customers (id);
ALTER TABLE customer_consents ADD CONSTRAINT fk_customer_consents_customer FOREIGN KEY (customer_id) REFERENCES customers (id);
ALTER TABLE social_bindings ADD CONSTRAINT fk_social_bindings_customer FOREIGN KEY (customer_id) REFERENCES customers (id);
CREATE INDEX idx_email_hash ON customers (email_hash);
CREATE FULLTEXT INDEX idx_name_pinyin ON customers (name_pinyin);
