-- Empty by design. A workspace can only be provisioned by an authorized local operator.
CREATE TABLE commerce_release_snapshots (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    manifest BLOB NOT NULL,
    configuration_bytes MEDIUMBLOB NOT NULL,
    rules_bytes MEDIUMBLOB NOT NULL,
    workflow_bytes MEDIUMBLOB NOT NULL,
    connector_bytes MEDIUMBLOB NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, release_id),
    CONSTRAINT chk_commerce_release_digest CHECK (release_id = SHA2(manifest, 256))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE commerce_release_activations (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    proof BLOB NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, release_id),
    CONSTRAINT fk_commerce_activation_snapshot FOREIGN KEY (tenant_id, maison_id, release_id)
        REFERENCES commerce_release_snapshots (tenant_id, maison_id, release_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE commerce_release_heads (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    active_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    PRIMARY KEY (tenant_id, maison_id),
    CONSTRAINT fk_commerce_active_release FOREIGN KEY (tenant_id, maison_id, active_id)
        REFERENCES commerce_release_activations (tenant_id, maison_id, release_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- Revocation may arrive before preparation or activation.
CREATE TABLE commerce_release_revocations (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    proof BLOB NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, release_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
