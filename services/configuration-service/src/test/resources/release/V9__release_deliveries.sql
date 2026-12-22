-- Proposed Management migration after V8. Platform provisions bindings separately.
-- Rotate binding_id on every change. Never reassign a retired binding_id.
CREATE TABLE IF NOT EXISTS config_release_workloads (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    application VARCHAR(16) NOT NULL,
    principal VARCHAR(255) NOT NULL,
    binding_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, application),
    UNIQUE KEY uq_release_principal (tenant_id, maison_id, principal),
    UNIQUE KEY uq_release_binding (binding_id),
    CONSTRAINT chk_release_application CHECK (application IN ('COMMERCE','PAYMENT','INTEGRATION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- Append-only. A conflicting report at the same sequence is independent evidence,
-- never a last-writer-wins replacement. The workspace head serializes writers.
CREATE TABLE IF NOT EXISTS config_release_deliveries (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    application VARCHAR(16) NOT NULL,
    binding_id VARCHAR(64) NOT NULL,
    principal VARCHAR(255) NOT NULL,
    report_sequence BIGINT NOT NULL,
    delivery_state VARCHAR(16) NOT NULL,
    configuration_sha CHAR(64) NOT NULL,
    rules_sha CHAR(64) NOT NULL,
    workflow_sha CHAR(64) NOT NULL,
    connector_sha CHAR(64) NOT NULL,
    issued_at_sec BIGINT NOT NULL,
    expires_at_sec BIGINT NOT NULL,
    KEY ix_delivery_current (tenant_id, maison_id, release_id, application, binding_id, report_sequence),
    CONSTRAINT fk_delivery_release FOREIGN KEY (tenant_id, maison_id, release_id)
        REFERENCES config_releases (tenant_id, maison_id, release_id),
    CONSTRAINT chk_delivery_sequence CHECK (report_sequence > 0),
    CONSTRAINT chk_delivery_state CHECK (delivery_state IN ('READY','FAILED','REVOKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
