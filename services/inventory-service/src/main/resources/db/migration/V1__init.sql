CREATE TABLE IF NOT EXISTS stock (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sku_id VARCHAR(64) NOT NULL,
  channel_id VARCHAR(64) NOT NULL,
  quantity_available INT NOT NULL DEFAULT 0,
  quantity_reserved INT NOT NULL DEFAULT 0,
  version BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME(3),
  updated_at DATETIME(3),
  UNIQUE KEY uk_sku_channel (sku_id, channel_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reservation_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  reservation_id VARCHAR(64) NOT NULL,
  sku_id VARCHAR(64) NOT NULL,
  channel_id VARCHAR(64) NOT NULL,
  quantity INT NOT NULL,
  status VARCHAR(24) NOT NULL,
  source VARCHAR(32) NOT NULL,
  order_id BIGINT,
  expired_at DATETIME(3),
  created_at DATETIME(3),
  UNIQUE KEY uk_reservation (reservation_id)
) ENGINE=InnoDB;
