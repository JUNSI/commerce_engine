CREATE TABLE field_mappings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    adapter_type VARCHAR(255),
    vendor VARCHAR(255),
    source_field VARCHAR(255),
    target_field VARCHAR(255),
    transform_rule VARCHAR(255),
    active BIT(1) NOT NULL,
    status VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    KEY idx_mapping_vendor (adapter_type, vendor, active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Technical transport reconciliation records. External fulfillment and
-- financial outcomes remain the responsibility of their assigned owners.
CREATE TABLE reconciliation_tasks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    task_code VARCHAR(64) NOT NULL,
    adapter_type VARCHAR(32),
    vendor VARCHAR(64),
    biz_date DATE,
    status VARCHAR(16),
    total_records INT,
    matched_records INT,
    discrepancy_count INT,
    result_summary TEXT,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_transport_task_code (task_code),
    KEY idx_transport_task_vendor_status (vendor, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE reconciliation_discrepancies (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    task_id BIGINT,
    biz_no VARCHAR(128),
    discrepancy_type VARCHAR(32),
    platform_amount DECIMAL(18,2),
    channel_amount DECIMAL(18,2),
    status VARCHAR(16),
    reason VARCHAR(512),
    resolution TEXT,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    KEY idx_transport_discrepancy_task (task_id),
    KEY idx_transport_discrepancy_status (status),
    CONSTRAINT fk_transport_discrepancy_task FOREIGN KEY (task_id) REFERENCES reconciliation_tasks(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
