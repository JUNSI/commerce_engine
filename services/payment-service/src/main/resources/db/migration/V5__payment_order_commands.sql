-- Standalone Payment only. Existing orders cannot be adopted by a new command.
CREATE TABLE payment_order_commands (
    command_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    request_hash BINARY(32) NOT NULL,
    origin_hash BINARY(32) NOT NULL,
    operation VARCHAR(16) NOT NULL,
    order_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    quote_id VARCHAR(128) NOT NULL,
    release_id VARCHAR(128) NOT NULL,
    merchant_id VARCHAR(128) NOT NULL,
    payment_no VARCHAR(32),
    response_status VARCHAR(24),
    channel_reference VARCHAR(255),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_proven_channel_operation (merchant_id, operation, channel_reference),
    KEY idx_payment_command_origin (payment_no, operation),
    CONSTRAINT chk_complete_receipt CHECK (
       (payment_no IS NULL AND response_status IS NULL AND channel_reference IS NULL)
       OR (payment_no IS NOT NULL AND response_status IS NOT NULL
           AND (operation = 'CREATE' OR channel_reference IS NOT NULL))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
