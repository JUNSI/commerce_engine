-- Commerce physical model compatibility only; no business seeds or workflow/provider activation.
CREATE TABLE fapiaos (
    amount DECIMAL(12,2) NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    issued_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    type VARCHAR(16) NOT NULL,
    bank_account VARCHAR(32),
    company_phone VARCHAR(32),
    fapiao_no VARCHAR(32) NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    original_fapiao_no VARCHAR(32),
    phone VARCHAR(32),
    provider VARCHAR(32) NOT NULL,
    tax_no VARCHAR(32),
    customer_id VARCHAR(64) NOT NULL,
    external_serial_no VARCHAR(64),
    bank_name VARCHAR(128),
    email VARCHAR(128),
    title VARCHAR(128) NOT NULL,
    company_address VARCHAR(256),
    red_flush_reason VARCHAR(256),
    error_message VARCHAR(512),
    external_pdf_url VARCHAR(512),
    items_json TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE fapiaos ADD CONSTRAINT uk_fapiaos_fapiao_no UNIQUE (fapiao_no);
