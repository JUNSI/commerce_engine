-- Commerce physical model compatibility only; no business seeds or workflow/provider activation.
CREATE TABLE notification_templates (
    active BIT NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(255),
    content VARCHAR(255),
    name VARCHAR(255),
    subject VARCHAR(255),
    template_code VARCHAR(255),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE notifications (
    max_retries INTEGER NOT NULL,
    retry_count INTEGER NOT NULL,
    created_at DATETIME(6),
    delivered_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    read_at DATETIME(6),
    sent_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    notification_no VARCHAR(32) NOT NULL,
    order_no VARCHAR(32),
    template_code VARCHAR(32),
    customer_id VARCHAR(64),
    external_message_id VARCHAR(64),
    recipient VARCHAR(128) NOT NULL,
    subject VARCHAR(256),
    error_message VARCHAR(512),
    content TEXT,
    variables_json TEXT,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE notifications ADD CONSTRAINT uk_notifications_notification_no UNIQUE (notification_no);
