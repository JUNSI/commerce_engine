-- Test-only Management projection. No backfill from unscoped Saga rows.
CREATE TABLE management_order_trace_grants (
    subject_id VARBINARY(256) NOT NULL,
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    order_ref VARBINARY(64) NOT NULL,
    PRIMARY KEY (subject_id, tenant_id, maison_id, market_id, seller_id, channel, order_ref)
);
CREATE TABLE management_order_trace (
    tenant_id VARBINARY(256) NOT NULL,
    maison_id VARBINARY(256) NOT NULL,
    market_id VARBINARY(256) NOT NULL,
    seller_id VARBINARY(256) NOT NULL,
    channel VARBINARY(256) NOT NULL,
    order_ref VARBINARY(64) NOT NULL,
    event_seq BIGINT NOT NULL CHECK (event_seq > 0),
    attempt_id VARCHAR(36) NOT NULL,
    quote_id VARCHAR(36) NOT NULL,
    release_id VARCHAR(64) NOT NULL,
    rule_id VARCHAR(36) NOT NULL,
    connection_id VARCHAR(36) NOT NULL,
    decision_code VARCHAR(32) NOT NULL,
    reason_code VARCHAR(32) NOT NULL,
    external_result VARCHAR(32) NOT NULL,
    order_state VARCHAR(32) NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, market_id, seller_id, channel, order_ref, event_seq)
);
