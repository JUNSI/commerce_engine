-- Standalone compatibility only. No imports, approval grants or transaction backfill.
CREATE TABLE adapter_config_history (
    id bigint not null auto_increment,
    adapter_vendor varchar(64) not null,
    change_type varchar(32),
    changed_at datetime(6),
    changed_by varchar(64),
    field_name varchar(64),
    new_value varchar(512),
    old_value varchar(512),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE adapter_health_checks (
    id bigint not null auto_increment,
    adapter_vendor varchar(64) not null,
    checked_at datetime(6),
    probe_type varchar(32),
    probe_url varchar(512),
    response_time_ms integer,
    result varchar(32),
    result_detail varchar(512),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE adapter_interfaces (
    id bigint not null auto_increment,
    adapter_vendor varchar(64) not null,
    created_at datetime(6),
    description varchar(512),
    http_method varchar(16),
    interface_code varchar(64) not null,
    interface_name varchar(128),
    path varchar(256),
    status varchar(32),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE adapter_metrics (
    id bigint not null auto_increment,
    adapter_vendor varchar(64) not null,
    avg_latency_ms integer,
    failure_calls integer,
    p99_latency_ms integer,
    qps integer,
    success_calls integer,
    success_rate decimal(5,2),
    total_calls integer,
    window_end datetime(6) not null,
    window_start datetime(6) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE adapters (
    id bigint not null auto_increment,
    active bit,
    auth_config_hint varchar(512),
    auth_type varchar(32),
    base_url varchar(256),
    capabilities varchar(512),
    circuit_breaker_config varchar(256),
    circuit_breaker_enabled bit,
    created_at datetime(6),
    description varchar(512),
    display_name varchar(128) not null,
    doc_url varchar(256),
    endpoint_url varchar(512),
    health_status varchar(32),
    last_heartbeat datetime(6),
    owner_team varchar(64),
    protocol varchar(32),
    rate_limit_qps integer,
    retry_policy varchar(256),
    sla_ms integer,
    timeout_ms integer,
    type varchar(32) not null,
    updated_at datetime(6),
    vendor varchar(64) not null,
    version varchar(32),
    weight integer,
    primary key (id),
    unique (vendor)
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

CREATE TABLE call_logs (
    id bigint not null auto_increment,
    adapter_type varchar(32) not null,
    adapter_vendor varchar(64) not null,
    created_at datetime(6),
    duration_ms integer,
    error_message varchar(512),
    method varchar(64),
    request_body varchar(2048),
    request_id varchar(64),
    response_body varchar(2048),
    status varchar(32),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE campaigns (
    id bigint not null auto_increment,
    code varchar(64) not null,
    created_at datetime(6),
    end_at varchar(32),
    name varchar(256) not null,
    start_at varchar(32),
    status varchar(32),
    type varchar(32),
    updated_at datetime(6),
    `value` integer not null,
    primary key (id),
    unique (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE care_tickets (
    id bigint not null auto_increment,
    assigned_to varchar(64),
    created_at datetime(6),
    customer_id varchar(32),
    description varchar(1024),
    evidence_urls varchar(1024),
    order_no varchar(32),
    priority varchar(8),
    refund_status varchar(16),
    return_reason varchar(256),
    status varchar(16),
    subject varchar(128),
    ticket_no varchar(32) not null,
    type varchar(16),
    updated_at datetime(6),
    primary key (id),
    unique (ticket_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE compliance_rules (
    id bigint not null auto_increment,
    action varchar(64),
    active bit not null,
    condition_expr varchar(1024),
    created_at datetime(6),
    gray_scale bit,
    name varchar(256) not null,
    rule_type varchar(64) not null,
    updated_at datetime(6),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE config_entries (
    id bigint not null auto_increment,
    config_key varchar(128) not null,
    config_value varchar(1024) not null,
    created_at datetime(6),
    description varchar(512),
    scope varchar(64),
    updated_at datetime(6),
    version integer not null,
    primary key (id),
    unique (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE crm_segments (
    id bigint not null auto_increment,
    active bit,
    created_at datetime(6),
    criteria varchar(2000),
    description varchar(512),
    member_count integer,
    name varchar(128) not null,
    segment_id varchar(128) not null,
    segment_type varchar(32),
    updated_at datetime(6),
    vendor varchar(64) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE crm_sync_records (
    id bigint not null auto_increment,
    created_at datetime(6),
    customer_id varchar(64),
    direction varchar(16),
    error_message varchar(512),
    payload varchar(4000),
    retry_count integer,
    sku varchar(64),
    status varchar(32),
    sync_type varchar(32),
    updated_at datetime(6),
    vendor varchar(64) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE customers (
    id bigint not null auto_increment,
    created_at datetime(6),
    customer_no varchar(64) not null,
    email varchar(128),
    name varchar(128) not null,
    phone varchar(32),
    status varchar(32),
    store_code varchar(32),
    tier varchar(32),
    updated_at datetime(6),
    primary key (id),
    unique (customer_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE feature_flags (
    id bigint not null auto_increment,
    created_at datetime(6),
    description varchar(512),
    enabled bit not null,
    flag_key varchar(128) not null,
    gray_scale_percent integer,
    name varchar(256) not null,
    updated_at datetime(6),
    white_list varchar(512),
    primary key (id),
    unique (flag_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE field_mappings (
    id bigint not null auto_increment,
    active bit,
    adapter_type varchar(32) not null,
    created_at datetime(6),
    sort_order integer,
    source_field varchar(128) not null,
    status varchar(32),
    target_field varchar(128) not null,
    transform_rule varchar(256),
    updated_at datetime(6),
    vendor varchar(64) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE import_export_jobs (
    id bigint not null auto_increment,
    completed_at datetime(6),
    created_at datetime(6),
    created_by varchar(64),
    entity_type varchar(64) not null,
    error_log varchar(4000),
    fail_records integer,
    file_url varchar(512),
    job_type varchar(16) not null,
    name varchar(256) not null,
    status varchar(32) not null,
    success_records integer,
    total_records integer,
    updated_at datetime(6),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE oms_switch_history (
    id bigint not null auto_increment,
    from_vendor varchar(64),
    operated_by varchar(64),
    reason varchar(512),
    switched_at datetime(6),
    to_vendor varchar(64),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE oms_sync_records (
    id bigint not null auto_increment,
    created_at datetime(6),
    error_message varchar(512),
    order_no varchar(64) not null,
    retry_count integer,
    status varchar(32),
    sync_type varchar(32),
    updated_at datetime(6),
    vendor varchar(64) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE order_items (
    id bigint not null auto_increment,
    created_at datetime(6),
    currency varchar(8),
    line_total decimal(19,4),
    name varchar(256) not null,
    order_id bigint not null,
    quantity integer not null,
    sku varchar(64) not null,
    unit_price decimal(19,4),
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE order_status_history (
    id bigint not null auto_increment,
    changed_by varchar(64),
    created_at datetime(6),
    from_status varchar(32),
    order_id bigint not null,
    reason varchar(256),
    to_status varchar(32) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE payment_transactions (
    id bigint not null auto_increment,
    amount decimal(19,4),
    created_at datetime(6),
    currency varchar(8),
    gateway_response varchar(512),
    payment_id bigint not null,
    status varchar(32) not null,
    tx_no varchar(64) not null,
    type varchar(32) not null,
    primary key (id),
    unique (tx_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE payments (
    id bigint not null auto_increment,
    amount decimal(19,4),
    created_at datetime(6),
    currency varchar(8),
    external_payment_id bigint,
    order_no varchar(64) not null,
    paid_at datetime(6),
    payment_method varchar(32),
    payment_no varchar(64) not null,
    status varchar(32) not null,
    third_party_tx_id varchar(128),
    updated_at datetime(6),
    primary key (id),
    unique (payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE permissions (
    id bigint not null auto_increment,
    created_at datetime(6),
    description varchar(512),
    module varchar(64),
    perm_code varchar(128) not null,
    perm_name varchar(256) not null,
    primary key (id),
    unique (perm_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE products (
    id bigint not null auto_increment,
    category varchar(64),
    created_at datetime(6),
    name varchar(256) not null,
    price integer not null,
    sku varchar(64) not null,
    status varchar(32),
    updated_at datetime(6),
    primary key (id),
    unique (sku)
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

CREATE TABLE referentials (
    id bigint not null auto_increment,
    active bit not null,
    category varchar(64) not null,
    code varchar(128) not null,
    created_at datetime(6),
    locale varchar(16),
    sort_order integer,
    updated_at datetime(6),
    `value` varchar(512) not null,
    primary key (id),
    key idx_ref_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE reservations (
    id bigint not null auto_increment,
    created_at datetime(6),
    order_no varchar(64) not null,
    quantity integer not null,
    reservation_no varchar(64) not null,
    sku varchar(64) not null,
    status varchar(32) not null,
    updated_at datetime(6),
    warehouse_code varchar(32),
    primary key (id),
    unique (reservation_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE role_permissions (
    id bigint not null auto_increment,
    created_at datetime(6),
    permission_id bigint not null,
    role_id bigint not null,
    primary key (id),
    unique (role_id, permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE roles (
    id bigint not null auto_increment,
    created_at datetime(6),
    description varchar(512),
    role_code varchar(64) not null,
    role_name varchar(128) not null,
    updated_at datetime(6),
    primary key (id),
    unique (role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE saga_instances (
    id bigint not null auto_increment,
    completed_at datetime(6),
    created_at datetime(6),
    current_step varchar(64),
    current_step_index integer,
    error_message varchar(512),
    orchestrator_saga_id varchar(64),
    order_no varchar(64) not null,
    saga_name varchar(128) not null,
    saga_type varchar(64) not null,
    started_at datetime(6),
    status varchar(32) not null,
    updated_at datetime(6),
    version integer,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE saga_step_logs (
    id bigint not null auto_increment,
    completed_at datetime(6),
    created_at datetime(6),
    error_message varchar(512),
    input_data varchar(1024),
    output_data varchar(1024),
    saga_instance_id bigint not null,
    sequence integer not null,
    started_at datetime(6),
    status varchar(32) not null,
    step_name varchar(64) not null,
    step_type varchar(16) not null,
    primary key (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE stocks (
    id bigint not null auto_increment,
    available_qty integer,
    created_at datetime(6),
    locked_qty integer,
    reserved_qty integer,
    sku varchar(64) not null,
    updated_at datetime(6),
    version integer,
    warehouse_code varchar(32) not null,
    primary key (id),
    unique (sku)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE stores (
    id bigint not null auto_increment,
    active bit not null,
    address varchar(512),
    assortments varchar(256),
    boutique_code varchar(64) not null,
    bsaod bit not null,
    city varchar(128),
    country varchar(16),
    created_at datetime(6),
    crm_code varchar(64),
    geo_lat float(53),
    geo_lng float(53),
    lead_time integer,
    name varchar(256) not null,
    pickup bit not null,
    sem_code varchar(64),
    services varchar(256),
    updated_at datetime(6),
    primary key (id),
    unique (boutique_code)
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

-- Keep historical snapshots and unknown audit outcomes intact.
ALTER TABLE admin_audit_logs
    ADD COLUMN trace_id VARCHAR(64),
    ADD COLUMN result VARCHAR(32);
