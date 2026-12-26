package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Refuse implicit adoption. Adapted from fd5d7d9c for main's sparse Flyway history. */
public class ApplicationMigrationComposer {
    private final ApplicationMigrationManifest manifest = new ApplicationMigrationManifest();

    public Flyway prepare(String owner, DataSource dataSource) {
        List<String> scripts = manifest.scripts(owner);
        try (Connection connection = dataSource.getConnection()) {
            verifyCatalog(connection, owner, scripts);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot verify migration history for " + owner, e);
        }
        return Flyway.configure().dataSource(dataSource)
                .locations("classpath:" + manifest.directory(owner))
                .placeholders(java.util.Map.of("ce_application_owner", owner, "ce_schema_scope", "application"))
                .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true)
                .outOfOrder(false).failOnMissingLocations(true).ignoreMigrationPatterns(new String[0])
                .load();
    }

    static void verifyCatalog(Connection connection, String owner, List<String> scripts) throws SQLException {
        if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())
                || connection.getCatalog() == null || connection.getCatalog().isBlank()) {
            throw new IllegalStateException("Selected MySQL catalog required");
        }
        boolean history = false;
        var tables = new java.util.HashSet<String>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()")) {
            if (!rows.next()) return;
            do {
                String name = rows.getString(1);
                history |= "flyway_schema_history".equals(name);
                tables.add(name.toLowerCase(java.util.Locale.ROOT));
            } while (rows.next());
        }
        if (!history) throw new IllegalStateException("Nonempty catalog without Flyway history");
        if ("integration".equals(owner) || "management".equals(owner)) {
            if (!tables.contains("ce_schema_owner")) {
                throw new IllegalStateException("Missing schema owner for " + owner);
            }
            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT singleton_id,owner,scope FROM ce_schema_owner")) {
                if (!rows.next() || rows.getInt(1) != 1 || !owner.equals(rows.getString(2))
                        || !"application".equals(rows.getString(3)) || rows.next()) {
                    throw new IllegalStateException("Migration owner or scope mismatch");
                }
            }
        }
        int index = 0;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT version,type,script,success FROM flyway_schema_history ORDER BY installed_rank")) {
            while (rows.next()) {
                String script = rows.getString(3);
                if (index >= scripts.size() || !scripts.get(index).equals(script)
                        || !script.startsWith("V" + rows.getString(1) + "__")
                        || !"SQL".equals(rows.getString(2)) || !rows.getBoolean(4)) {
                    throw new IllegalStateException("Unrecognized or failed migration at position " + (index + 1));
                }
                index++;
            }
        }
        var pending = scripts.subList(index, scripts.size());
        // MySQL commits DDL statement by statement. Check the entire remaining chain
        // before Flyway can change an index/column or silently adopt an existing table.
        for (String script : pending) {
            for (String table : createdTables(script)) {
                if (tables.contains(table)) {
                    throw new IllegalStateException("Untracked table " + table + " before " + script);
                }
            }
        }
        if (pending.contains("V39__ownership_principal_keys.sql")) {
            // MySQL commits each ALTER separately. Detect conflicts on either table
            // before changing the first one, including an untracked partial upgrade.
            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("""
                         SELECT 1 FROM information_schema.columns
                          WHERE table_schema = DATABASE() AND table_name IN ('order_ownership','cart_ownership')
                            AND column_name = 'principal_key'
                         UNION ALL
                         SELECT 1 FROM information_schema.statistics
                          WHERE table_schema = DATABASE() AND table_name IN ('order_ownership','cart_ownership')
                            AND index_name IN ('idx_order_principal','idx_cart_principal')
                         UNION ALL
                         SELECT 1 FROM information_schema.table_constraints
                          WHERE constraint_schema = DATABASE()
                            AND constraint_name IN ('chk_order_principal_size','chk_cart_principal_size')
                         """)) {
                if (rows.next()) throw new IllegalStateException("Untracked principal ownership metadata");
            }
        }
        if (index == 0) throw new IllegalStateException("Empty history on nonempty catalog");
    }

    private static List<String> createdTables(String script) {
        return switch (script) {
            case "V22__order_ownership.sql" -> List.of("order_ownership", "order_line_stock_snapshot");
            case "V23__cart_and_order_line_ownership.sql" -> List.of("cart_ownership");
            case "V27__saga_instance_ownership.sql" -> List.of("saga_instance_ownership");
            case "V4__payment_and_refund_ownership.sql" -> List.of("payment_ownership", "refund_ownership");
            case "V2__configuration_and_approval.sql" -> List.of("config_entries", "feature_flags",
                    "compliance_rules", "approval_chains", "approval_instances", "approval_steps", "config_history");
            case "V3__administrative_governance.sql" -> List.of("admin_audit_logs", "roles",
                    "permissions", "role_permissions");
            case "V5__tenant_configuration_drafts.sql" -> List.of("config_entry_ownership");
            case "V2__transport_message_audit.sql" -> List.of("message_audits");
            case "V3__transport_reconciliation.sql" -> List.of("reconciliation_tasks", "reconciliation_discrepancies");
            case "V5__atomic_inbox.sql", "V6__atomic_inbox.sql" -> List.of("inbox_aggregate_versions");
            case "V8__payment_domain.sql" -> List.of("payments", "refunds", "payment_rules",
                    "reconciliation_records", "payment_transactions");
            case "V37__mysql_event_tables.sql" -> List.of("consumed_events", "outbox_events", "inbox_aggregate_versions");
            case "V38__commerce_mapped_tables.sql" -> List.of("orders", "order_items", "order_idempotency",
                    "order_status_history", "products", "carts", "cart_items", "customer_addresses",
                    "customer_consents", "customer_pii_records", "customers", "social_bindings", "campaigns",
                    "stock", "reservations", "back_in_stock_registrations", "campaign_ownership",
                    "inventory_ownership", "scoped_command_receipts", "dead_letter_events", "idempotency_records");
            case "V40__checkout_cart_lineage.sql" -> List.of("checkout_cart_lineage");
            case "V41__checkout_quote_snapshot.sql" -> List.of("checkout_quote_snapshot");
            case "V42__order_checkout_quote.sql" -> List.of("order_checkout_quote");
            case "V43__scoped_command_receipt.sql" -> List.of("scoped_command_receipt");
            case "V44__checkout_invoice_request.sql" -> List.of("checkout_invoice_request");
            default -> List.of();
        };
    }
}
