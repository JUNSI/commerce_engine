-- Preserve unverified history with a NULL tenant. Never infer a historical tenant or cursor.
ALTER TABLE consumed_events
    DROP INDEX event_id,
    MODIFY event_id VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY handler_name VARCHAR(128) COLLATE utf8mb4_0900_bin NOT NULL,
    ADD COLUMN tenant_id VARCHAR(64) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN aggregate_source VARCHAR(256) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN aggregate_id VARCHAR(128) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN aggregate_version BIGINT NULL,
    ADD COLUMN event_fingerprint VARCHAR(64) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN processing_token VARCHAR(64) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN outcome VARCHAR(16) NULL,
    -- Inherit the existing table collation, preserving the historical event-ID comparison semantics.
    ADD COLUMN legacy_event_id VARCHAR(64) GENERATED ALWAYS AS
        (CASE WHEN tenant_id IS NULL THEN event_id ELSE NULL END) STORED,
    ADD KEY idx_inbox_legacy_scope(tenant_id,handler_name,legacy_event_id),
    ADD UNIQUE KEY uq_inbox_tenant_consumer_event(tenant_id,handler_name,event_id);

CREATE TABLE inbox_aggregate_versions (
    tenant_id VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    consumer_name VARCHAR(128) COLLATE utf8mb4_0900_bin NOT NULL,
    aggregate_source VARCHAR(256) COLLATE utf8mb4_0900_bin NOT NULL,
    aggregate_id VARCHAR(128) COLLATE utf8mb4_0900_bin NOT NULL,
    last_version BIGINT NULL,
    last_event_id VARCHAR(64) COLLATE utf8mb4_0900_bin NULL,
    PRIMARY KEY(tenant_id,consumer_name,aggregate_source,aggregate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
