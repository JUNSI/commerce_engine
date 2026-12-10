-- V5__return_refund_support.sql
-- Return and refund request management

CREATE TABLE return_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    return_no VARCHAR(32) NOT NULL UNIQUE,
    order_no VARCHAR(32) NOT NULL,
    order_id BIGINT NOT NULL,
    customer_id VARCHAR(64),
    return_type VARCHAR(24), -- RETURN / EXCHANGE / REFUND_ONLY
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING', -- PENDING / APPROVED / PICKUP_SCHEDULED / RECEIVED / INSPECTED / REFUNDED / CLOSED
    reason VARCHAR(256),
    pickup_tracking_no VARCHAR(64),
    warehouse_receipt_at DATETIME,
    inspection_result VARCHAR(24), -- PASS / REJECT / PARTIAL
    refund_amount DECIMAL(12,2),
    refund_status VARCHAR(24), -- PENDING / PROCESSING / SUCCESS / FAILED
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_order_no (order_no),
    KEY idx_status (status),
    KEY idx_customer_id (customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;