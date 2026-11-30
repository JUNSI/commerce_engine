-- Current Commerce entity compatibility only; no seeds, definition approval or external action.
-- CE projection/receipt storage; OMS remains reservation/allocation/fulfilment authority.
CREATE TABLE stock (
    available INTEGER NOT NULL,
    confirmed INTEGER NOT NULL,
    reserved INTEGER NOT NULL,
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    channel_id VARCHAR(255) NOT NULL,
    sku_id VARCHAR(255) NOT NULL,
    warehouse_code VARCHAR(255),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE reservations (
    quantity INTEGER NOT NULL,
    created_at DATETIME(6),
    expire_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    reservation_no VARCHAR(32) NOT NULL,
    source VARCHAR(32),
    order_id VARCHAR(64),
    sku VARCHAR(64) NOT NULL,
    reason VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_res_sku ON reservations (sku);

CREATE INDEX idx_res_status ON reservations (status);

ALTER TABLE reservations ADD CONSTRAINT uk_reservations_reservation_no UNIQUE (reservation_no);

CREATE TABLE back_in_stock_registrations (
    created_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    channel VARCHAR(32),
    customer_external_id VARCHAR(64),
    sku VARCHAR(64) NOT NULL,
    email VARCHAR(128),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
