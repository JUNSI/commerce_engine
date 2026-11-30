-- Commerce physical model compatibility only; no seeded jobs, external actions or legacy adoption.
CREATE TABLE care_tickets (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    assigned_to VARCHAR(255),
    customer_id VARCHAR(255),
    description VARCHAR(255),
    evidence_urls VARCHAR(255),
    order_no VARCHAR(255),
    priority VARCHAR(255),
    refund_status VARCHAR(255),
    return_reason VARCHAR(255),
    status VARCHAR(255),
    subject VARCHAR(255),
    ticket_no VARCHAR(255),
    type VARCHAR(255),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
