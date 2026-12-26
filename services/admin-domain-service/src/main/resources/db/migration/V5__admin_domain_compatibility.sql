-- Standalone compatibility only. No imports, approval grants or transaction backfill.
CREATE TABLE admin_audit_logs (
    id bigint not null auto_increment,
    action varchar(64) not null,
    after_snapshot text,
    before_snapshot text,
    created_at datetime(6),
    entity_id varchar(128) not null,
    entity_type varchar(64) not null,
    ip_address varchar(64),
    operator varchar(128),
    operator_id varchar(64),
    request_path varchar(512),
    result varchar(32),
    trace_id varchar(64),
    user_agent varchar(512),
    primary key (id),
    key idx_audit_entity (entity_type, entity_id),
    key idx_audit_operator (operator),
    key idx_audit_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE approval_history (
    id bigint not null auto_increment,
    approval_id bigint not null,
    comment varchar(512),
    created_at datetime(6),
    from_status varchar(32) not null,
    operator varchar(64) not null,
    operator_role varchar(32),
    to_status varchar(32) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE approvals (
    id bigint not null auto_increment,
    approval_no varchar(64) not null,
    approved_at datetime(6),
    approver varchar(64),
    comment varchar(512),
    created_at datetime(6),
    requested_at datetime(6),
    requester varchar(64) not null,
    status varchar(16) not null,
    target_no varchar(64) not null,
    target_type varchar(32) not null,
    type varchar(32) not null,
    updated_at datetime(6),
    primary key (id),
    unique (approval_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE reconciliation_records (
    id bigint not null auto_increment,
    adapter_vendor varchar(64),
    adjusted_at datetime(6),
    adjusted_by varchar(64),
    channel varchar(16),
    channel_amount decimal(19,4),
    closed_at datetime(6),
    closed_by varchar(64),
    confirmed_at datetime(6),
    confirmed_by varchar(64),
    created_at datetime(6),
    diff_amount decimal(19,4),
    order_no varchar(32),
    payment_no varchar(32),
    platform_amount decimal(19,4),
    reconciliation_no varchar(32) not null,
    remark varchar(512),
    status varchar(16),
    updated_at datetime(6),
    primary key (id),
    unique (reconciliation_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE work_items (
    id bigint not null auto_increment,
    action_type varchar(32) not null,
    assignee varchar(64),
    created_at datetime(6),
    description varchar(512),
    lock_expired_at datetime(6),
    lock_holder varchar(64),
    priority varchar(8) not null,
    required_roles varchar(256),
    resource_id varchar(64) not null,
    resource_type varchar(32) not null,
    sla_deadline datetime(6),
    status varchar(16) not null,
    title varchar(256) not null,
    updated_at datetime(6),
    work_id varchar(64) not null,
    primary key (id),
    unique (work_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
