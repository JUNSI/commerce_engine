-- Standalone Care owns these tables. V4 adds the sync fields.
CREATE TABLE care_tickets (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    ticket_no VARCHAR(255),
    order_no VARCHAR(255),
    customer_id VARCHAR(255),
    type VARCHAR(255),
    status VARCHAR(255),
    priority VARCHAR(255),
    subject VARCHAR(255),
    description VARCHAR(255),
    assigned_to VARCHAR(255),
    evidence_urls VARCHAR(255),
    return_reason VARCHAR(255),
    refund_status VARCHAR(255),
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    INDEX idx_ticket_order (order_no),
    INDEX idx_ticket_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE care_ticket_comments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    ticket_id BIGINT NOT NULL,
    author VARCHAR(64),
    content TEXT,
    created_at DATETIME(3),
    updated_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    INDEX idx_comment_ticket_created (ticket_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
