-- Payment callback receipt ledger: deduplicates PSP callbacks and audits rejected/failed events.
CREATE TABLE IF NOT EXISTS payment_callback_receipts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    provider VARCHAR(64) NOT NULL,
    event_key VARCHAR(191) NOT NULL,
    payment_no VARCHAR(64),
    payload_hash VARCHAR(128),
    received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    outcome VARCHAR(32) NOT NULL,
    UNIQUE KEY uk_payment_callback_event_key (event_key),
    KEY idx_payment_callback_payment (provider, payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
