-- Commerce physical model compatibility only; no seeded jobs, external actions or legacy adoption.
CREATE TABLE `retail-documents` (
    currency VARCHAR(4) NOT NULL,
    print_count INTEGER NOT NULL,
    total_amount DECIMAL(12,2) NOT NULL,
    created_at DATETIME(6),
    emailed_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    printed_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    voided_at DATETIME(6),
    document_type VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    associate_id VARCHAR(32),
    document_no VARCHAR(32) NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    store_id VARCHAR(32),
    customer_id VARCHAR(64) NOT NULL,
    email_recipient VARCHAR(128),
    void_reason VARCHAR(256),
    pdf_url VARCHAR(512),
    items_json TEXT,
    payments_json TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE `retail-documents` ADD CONSTRAINT uk_retail_documents_document_no UNIQUE (document_no);
