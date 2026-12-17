-- Workspace heads are provisioned separately. Never adopt a legacy draft or create an active release here.
CREATE TABLE config_releases (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    manifest BLOB NOT NULL,
    prepared_by VARCHAR(128) NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, release_id),
    CONSTRAINT chk_config_release_digest CHECK (release_id = SHA2(manifest, 256))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE config_release_heads (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    active_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    PRIMARY KEY (tenant_id, maison_id),
    CONSTRAINT fk_config_active_release FOREIGN KEY (tenant_id, maison_id, active_id)
        REFERENCES config_releases (tenant_id, maison_id, release_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE config_release_activations (
    tenant_id VARCHAR(64) NOT NULL,
    maison_id VARCHAR(64) NOT NULL,
    release_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    activated_by VARCHAR(128) NOT NULL,
    PRIMARY KEY (tenant_id, maison_id, release_id),
    CONSTRAINT fk_config_activation_release FOREIGN KEY (tenant_id, maison_id, release_id)
        REFERENCES config_releases (tenant_id, maison_id, release_id),
    CONSTRAINT fk_config_previous_release FOREIGN KEY (tenant_id, maison_id, previous_id)
        REFERENCES config_releases (tenant_id, maison_id, release_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
