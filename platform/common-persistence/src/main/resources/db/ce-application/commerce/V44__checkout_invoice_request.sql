-- Preserve the submitted request separately from any subsequently issued invoice.
CREATE TABLE checkout_invoice_request (
    order_id BIGINT NOT NULL PRIMARY KEY,
    request_body JSON NOT NULL,
    CONSTRAINT fk_checkout_invoice_request FOREIGN KEY (order_id) REFERENCES order_checkout_quote(order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
