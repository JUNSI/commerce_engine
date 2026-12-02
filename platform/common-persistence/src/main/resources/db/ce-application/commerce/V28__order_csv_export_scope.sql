-- Only new authorized Commerce exports get scope and an artifact reference.
CREATE TABLE order_csv_export_scope (
    job_id BIGINT NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    market_id VARCHAR(64) NOT NULL,
    selling_legal_entity_id VARCHAR(64) NOT NULL,
    filters JSON NOT NULL,
    lease_token CHAR(36),
    lease_until DATETIME(3),
    artifact_token CHAR(36),
    PRIMARY KEY (job_id),
    UNIQUE KEY uk_order_csv_artifact (artifact_token),
    KEY idx_order_csv_claim (artifact_token, lease_until, job_id),
    KEY idx_order_csv_scope_job (tenant_id, maison_id, market_id, selling_legal_entity_id, job_id),
    CONSTRAINT fk_order_csv_export_job FOREIGN KEY (job_id) REFERENCES `import-exports`(id),
    CONSTRAINT ck_order_csv_lease CHECK ((lease_token IS NULL) = (lease_until IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
