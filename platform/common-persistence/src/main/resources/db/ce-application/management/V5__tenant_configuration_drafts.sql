-- Existing configuration rows do not imply tenant assignments or a Group grant.
ALTER TABLE config_entries
    MODIFY config_key VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    ADD UNIQUE KEY uk_config_entry_id_key (id, config_key);

CREATE TABLE config_entry_ownership (
    config_entry_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    config_key VARCHAR(255) NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (config_entry_id),
    UNIQUE KEY uk_config_draft_scope_key (tenant_id, maison_id, config_key),
    CONSTRAINT fk_config_entry_ownership_key FOREIGN KEY (config_entry_id, config_key)
        REFERENCES config_entries(id, config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
