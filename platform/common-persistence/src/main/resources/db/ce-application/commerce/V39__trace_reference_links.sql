-- Canonical trace reference links for exact reference lookup (replaces details_json LIKE matching).
CREATE TABLE IF NOT EXISTS transaction_trace_reference_links (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    event_id BIGINT NOT NULL,
    reference_type VARCHAR(32) NOT NULL,
    reference_id VARCHAR(128) NOT NULL,
    created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_trace_ref_link (tenant_id, event_id, reference_id),
    KEY idx_trace_ref_lookup (tenant_id, reference_id),
    KEY idx_trace_ref_event (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
