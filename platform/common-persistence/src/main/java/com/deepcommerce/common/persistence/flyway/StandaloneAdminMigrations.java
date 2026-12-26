package com.deepcommerce.common.persistence.flyway;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

/** Standalone schemas only. MySQL cannot roll back a partially executed sequence of DDL. */
public final class StandaloneAdminMigrations {
    private StandaloneAdminMigrations() {}

    private record Step(String script, Set<String> tables) {
        Step(String script, String... names) {
            this(script, Set.of(names));
        }
    }

    private static final Step EVENTS = new Step("V2__outbox.sql",
            "outbox_events", "consumed_events", "dead_letter_events");
    private static final List<Step> BFF = List.of(
            new Step("V1__init.sql", "admin_audit_logs"),
            EVENTS,
            new Step("V3__platform_enhancements.sql", "idempotency_records"),
            new Step("V4__saga_definitions.sql", "saga_definitions"),
            new Step("V5__return_refund_support.sql", "return_requests"),
            new Step("V6__pending_events.sql", "pending_events"),
            new Step("V7__order_projection.sql", "orders"),
            new Step("V8__order_projection_decisions.sql"),
            new Step("V9__admin_bff_event_schema.sql", "inbox_aggregate_versions"),
            new Step("V10__admin_bff_compatibility.sql",
                    "adapter_config_history", "adapter_health_checks", "adapter_interfaces", "adapter_metrics",
                    "adapters", "approval_history", "approvals", "call_logs", "campaigns", "care_tickets",
                    "compliance_rules", "config_entries", "crm_segments", "crm_sync_records", "customers",
                    "feature_flags", "field_mappings", "import_export_jobs", "oms_switch_history",
                    "oms_sync_records", "order_items", "order_status_history", "payment_transactions",
                    "payments", "permissions", "products", "reconciliation_records", "referentials",
                    "reservations", "role_permissions", "roles", "saga_instances", "saga_step_logs", "stocks",
                    "stores", "work_items"));
    private static final List<Step> DOMAIN = List.of(
            EVENTS,
            new Step("V3__admin_domain_platform.sql", "idempotency_records"),
            new Step("V4__admin_domain_events.sql", "inbox_aggregate_versions"),
            new Step("V5__admin_domain_compatibility.sql", "admin_audit_logs", "approval_history",
                    "approvals", "reconciliation_records", "work_items"));

    public static void migrateBff(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        int version = verifyHistory(jdbc, BFF, 1);
        if (version < 9) {
            StandaloneUpgradePreflight.requireLegacyEvents(jdbc, version);
        }
        if (version > 0 && version < 10) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "admin_audit_logs", Set.of(
                    "id", "entity_type", "entity_id", "action", "operator", "operator_id", "before_snapshot",
                    "after_snapshot", "ip_address", "user_agent", "request_path", "created_at"), Set.of());
        }
        flyway.migrate();
    }

    public static void migrateDomain(Flyway flyway) {
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        int version = verifyHistory(jdbc, DOMAIN, 2);
        if (version < 4) {
            StandaloneUpgradePreflight.requireLegacyEvents(jdbc, version);
        }
        flyway.migrate();
    }

    private static int verifyHistory(JdbcTemplate jdbc, List<Step> steps, int first) {
        var actual = new HashSet<>(jdbc.queryForList("""
                SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()
                """, String.class));
        if (actual.isEmpty()) return 0;
        if (!actual.remove("flyway_schema_history")) {
            throw new IllegalStateException("Untracked Admin schema requires manual review");
        }
        var applied = jdbc.query("SELECT * FROM flyway_schema_history ORDER BY installed_rank", (rs, i) -> {
            if (i >= steps.size() || !Integer.toString(first + i).equals(rs.getString("version"))
                    || !steps.get(i).script().equals(rs.getString("script")) || !"SQL".equals(rs.getString("type"))
                    || !rs.getBoolean("success") || rs.getObject("checksum") == null) {
                throw new IllegalStateException("Unexpected Admin history requires manual review");
            }
            return steps.get(i);
        });
        if (applied.isEmpty()) throw new IllegalStateException("Empty Admin history requires manual review");
        int version = first + applied.size() - 1;
        var expected = new HashSet<String>();
        applied.forEach(step -> expected.addAll(step.tables()));
        // V7 also accepts the previously deployed order projection with its original precision.
        if (first == 1 && version <= 7 && actual.contains("orders")) {
            StandaloneUpgradePreflight.requireLegacyTable(jdbc, "orders", Set.of(
                    "id", "order_no", "status", "customer_id", "total_amount", "currency", "channel",
                    "cancel_reason", "risk_decision", "risk_reason", "created_at", "updated_at"), Set.of());
            expected.add("orders");
        }
        if (!expected.equals(actual)) {
            throw new IllegalStateException("Admin tables inconsistent with migration history; manual review required");
        }
        return version;
    }
}
