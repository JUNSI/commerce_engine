-- Local command receipt and the business write commit together. Never adopt global legacy keys.
CREATE TABLE scoped_command_receipt (
    tenant_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    actor_digest BINARY(32) NOT NULL,
    command_name VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    request_key BINARY(16) NOT NULL,
    request_digest BINARY(32) NOT NULL,
    claim_id BINARY(16) NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    result_ref VARCHAR(128),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, actor_digest, command_name, request_key),
    CONSTRAINT chk_command_result CHECK (
        (state IN ('PENDING', 'UNKNOWN') AND result_ref IS NULL)
        OR (state = 'COMPLETED' AND result_ref IS NOT NULL AND CHAR_LENGTH(TRIM(result_ref)) > 0)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
