-- Historical events lack trusted creation facts. Preserve them; the relay quarantines them.
ALTER TABLE outbox_events
    ADD COLUMN event_id VARCHAR(64) COLLATE utf8mb4_bin NULL,
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_bin NULL,
    ADD COLUMN source_service VARCHAR(128) NULL,
    ADD COLUMN release_id VARCHAR(128) NULL,
    ADD COLUMN correlation_id VARCHAR(128) NULL,
    ADD COLUMN channel VARCHAR(64) NULL,
    ADD COLUMN store_code VARCHAR(64) NULL,
    ADD COLUMN biz_key VARCHAR(256) NULL,
    ADD COLUMN lease_token VARCHAR(64) COLLATE utf8mb4_bin NULL,
    ADD COLUMN lease_until DATETIME(3) NULL,
    ADD UNIQUE KEY uq_outbox_event_id(event_id),
    ADD KEY idx_outbox_claim(processed_at,lease_until,created_at,id);
