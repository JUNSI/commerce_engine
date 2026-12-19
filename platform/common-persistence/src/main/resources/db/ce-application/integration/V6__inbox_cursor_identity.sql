-- main maps the cursor through a generated JPA identity and a last-update timestamp.
-- Keep the candidate compound key and its existing consumer isolation.
ALTER TABLE inbox_aggregate_versions
    ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
    ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3),
    ADD KEY idx_inbox_aggregate_consumer (tenant_id, consumer_name);
