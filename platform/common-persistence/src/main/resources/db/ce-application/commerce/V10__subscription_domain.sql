-- Commerce physical model compatibility only; no business seeds or workflow/provider activation.
CREATE TABLE subscriptions (
    amount DECIMAL(12,2) NOT NULL,
    auto_renew BIT NOT NULL,
    currency VARCHAR(4) NOT NULL,
    max_pauses INTEGER NOT NULL,
    pause_count INTEGER NOT NULL,
    cancelled_at DATETIME(6),
    created_at DATETIME(6),
    ended_at DATETIME(6),
    id BIGINT NOT NULL AUTO_INCREMENT,
    next_billing_at DATETIME(6),
    paused_until DATETIME(6),
    started_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    billing_cycle VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    payment_method VARCHAR(32),
    plan_code VARCHAR(32) NOT NULL,
    subscription_no VARCHAR(32) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    plan_name VARCHAR(64) NOT NULL,
    cancel_reason VARCHAR(256),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE subscriptions ADD CONSTRAINT uk_subscriptions_subscription_no UNIQUE (subscription_no);
