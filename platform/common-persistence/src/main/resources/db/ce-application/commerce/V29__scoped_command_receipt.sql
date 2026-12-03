-- Local command receipt and corresponding business write commit together.
CREATE TABLE scoped_command_receipt (
    tenant_id VARCHAR(64) NOT NULL,
    actor_digest BINARY(32) NOT NULL,
    command_name VARCHAR(40) NOT NULL,
    request_key BINARY(16) NOT NULL,
    request_digest BINARY(32) NOT NULL,
    claim_id BINARY(16) NOT NULL,
    result_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, actor_digest, command_name, request_key),
    CHECK (result_id IS NULL OR result_id > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
