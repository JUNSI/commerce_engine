-- TEST ONLY domain composition; legacy scripts remain unchanged.
CREATE TABLE IF NOT EXISTS stores (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- No shrinking, dropping or renaming existing legacy columns or rows.
ALTER TABLE stores
    ADD COLUMN boutique_code VARCHAR(255),
    ADD COLUMN sem_code VARCHAR(255),
    ADD COLUMN crm_code VARCHAR(255),
    ADD COLUMN name VARCHAR(255),
    ADD COLUMN country VARCHAR(255),
    ADD COLUMN city VARCHAR(255),
    ADD COLUMN address VARCHAR(255),
    ADD COLUMN pickup BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN bsaod BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN services VARCHAR(255),
    ADD COLUMN assortments VARCHAR(255),
    ADD COLUMN geo_lat DOUBLE,
    ADD COLUMN geo_lng DOUBLE,
    ADD COLUMN lead_time INT,
    ADD COLUMN active BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN opening_hours TEXT,
    ADD COLUMN version BIGINT DEFAULT 0,
    ADD COLUMN channels VARCHAR(128),
    ADD COLUMN edd_type VARCHAR(32),
    ADD COLUMN edd_lead_time_hours INT,
    ADD COLUMN edd_cutoff_time VARCHAR(8);
