-- Tenant-scoped idempotency receipts for runtime commands.
CREATE TABLE IF NOT EXISTS scoped_command_receipts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    command_id VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    command_type VARCHAR(64) NOT NULL,
    operator_id VARCHAR(64),
    request_hash VARCHAR(64),
    result VARCHAR(16),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_scoped_command_receipt (tenant_id, command_id, command_type),
    KEY idx_scoped_command_order (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
