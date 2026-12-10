package com.deepcommerce.common.persistence.flyway;

import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;

/** Reads the single approved D-03 source. Service modules are never independent application owners. */
public final class ApplicationMigrationManifest {
    public static final String SOURCE = "META-INF/ce/contracts/dependencies.yaml";
    private static final String BASE = "deployment_baseline.";
    private static final Set<String> APPLICATIONS = Set.of("commerce", "payment", "integration", "management");

    public record Application(String id, String databaseOwner, Set<String> roles, Set<String> domainModules,
                              Set<String> adapterModules, Set<String> channelModules) {
        public Set<String> requiredMigrationModules() {
            var modules = new HashSet<>(domainModules);
            modules.addAll(adapterModules);
            return Set.copyOf(modules);
        }
    }

    private final Map<String, Application> applications;
    private final Map<String, String> moduleOwners;
    private final Map<String, String> roleOwners;
    private final Set<String> sharedModules;
    private final boolean productionSource;

    public ApplicationMigrationManifest() {
        this(new ClassPathResource(SOURCE), true);
    }

    // Package-private for deliberately bounded composition fixtures; never a runtime property override.
    ApplicationMigrationManifest(Resource source) {
        this(source, false);
    }

    private ApplicationMigrationManifest(Resource source, boolean productionSource) {
        this.productionSource = productionSource;
        var factory = new YamlPropertiesFactoryBean();
        factory.setResources(source);
        Properties properties = factory.getObject();
        if (properties == null || !"D-03".equals(properties.getProperty(BASE + "decision"))
                || !"confirmed-architecture-implementation-map".equals(properties.getProperty(BASE + "status"))) {
            throw new IllegalStateException("Approved deployment_baseline is missing from " + source.getDescription());
        }
        var declaredApplications = new HashSet<String>();
        String appPrefix = BASE + "applications.";
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(appPrefix)) declaredApplications.add(key.substring(appPrefix.length()).split("\\.", 2)[0]);
        }
        if (!declaredApplications.equals(APPLICATIONS)) throw new IllegalStateException("Deployment map must declare exactly the four D-03 applications");
        var apps = new HashMap<String, Application>();
        var owners = new HashMap<String, String>();
        var roles = new HashMap<String, String>();
        for (String id : APPLICATIONS) {
            String prefix = BASE + "applications." + id + ".";
            if (!id.equals(properties.getProperty(prefix + "database_owner"))) {
                throw new IllegalStateException("Unknown/missing application database owner: " + id);
            }
            Application app = new Application(id, id, list(properties, prefix + "deployment_roles"),
                    list(properties, prefix + "domain_modules"), list(properties, prefix + "adapter_modules"),
                    list(properties, prefix + "channel_modules"));
            if (app.roles().isEmpty()) throw new IllegalStateException("Application has no deployment role: " + id);
            for (String role : app.roles()) unique(roles, role, id);
            for (String module : app.domainModules()) unique(owners, module, id);
            for (String module : app.adapterModules()) unique(owners, module, id);
            for (String module : app.channelModules()) unique(owners, module, id);
            apps.put(id, app);
        }
        var shared = new HashSet<String>();
        for (String group : Set.of("shared_code_modules", "shared_platform_modules", "test_support_modules")) {
            for (String module : list(properties, BASE + group)) {
                if (!shared.add(module)) throw new IllegalStateException("Duplicate shared module assignment: " + module);
            }
        }
        for (String module : shared) {
            if (owners.containsKey(module)) throw new IllegalStateException("Shared module has independent database ownership: " + module);
        }
        applications = Map.copyOf(apps);
        moduleOwners = Map.copyOf(owners);
        roleOwners = Map.copyOf(roles);
        sharedModules = Set.copyOf(shared);
    }

    public Application application(String id) {
        Application app = applications.get(id);
        if (app == null) throw new IllegalArgumentException("Unknown application owner: " + id);
        return app;
    }

    public Map<String, Application> applications() { return applications; }

    public String ownerForRole(String role) {
        String owner = roleOwners.get(role);
        if (owner == null) throw new IllegalArgumentException("Unknown deployment role: " + role);
        return owner;
    }

    /** Shared identity/platform/test code has no independent database; BFFs belong to Commerce. */
    public Optional<String> ownerForModule(String module) {
        if (sharedModules.contains(module)) return Optional.empty();
        String owner = moduleOwners.get(module);
        if (owner == null) throw new IllegalArgumentException("Unknown module: " + module);
        return Optional.of(owner);
    }

    public Set<String> modules() {
        var modules = new HashSet<>(sharedModules);
        modules.addAll(moduleOwners.keySet());
        return Set.copyOf(modules);
    }

    public Set<String> missingMigrationModules(String application) {
        // Registered empty-catalog domain contributions; readiness still requires the full approved application map.
        Set<String> available = switch (application) {
            case "commerce" -> Set.of("store-service", "order-service", "catalog-service", "cart-service", "customer-service", "address-service", "delivery-service", "campaign-service", "subscription-service", "fapiao-service", "notification-service", "care-service", "retail-document-service", "import-export-service", "scheduler-service", "inventory-service", "compliance-service", "detection-service", "referential-service", "saga-orchestrator-service");
            case "payment" -> Set.of("payment-service", "pay-alipay-adapter", "pay-wechat-adapter", "pay-unionpay-adapter", "pay-unionpay-ums-adapter", "pay-cod-adapter");
            case "management" -> Set.of("configuration-service", "admin-bff-service");
            // These non-PSP adapters contribute shared transport persistence once, not one table set each.
            case "integration" -> Set.of("oms-baison-adapter", "oms-baozun-adapter", "oms-sap-adapter", "oms-custom-adapter", "oms-wangdiantong-adapter", "logi-sf-adapter", "logi-xforce-adapter", "fapiao-xforce-adapter", "addr-tencent-adapter", "map-matchbox-adapter", "swse-adapter", "sap-po-adapter", "tmall-adapter", "crm-webpower-adapter", "rwf-adapter");
            default -> Set.of();
        };
        var missing = new HashSet<>(application(application).requiredMigrationModules());
        missing.removeAll(available);
        return Set.copyOf(missing);
    }

    /** Migration-schema readiness only; never application, callback, governance or live PSP readiness. */
    public void requireRuntimeReady(String application) {
        Set<String> missing = missingMigrationModules(application);
        if (!missing.isEmpty() || scripts(application).isEmpty()) {
            throw new IllegalStateException("Application migration is not ready: " + application + "; missing modules="
                    + new java.util.TreeSet<>(missing) + "; migration schema assembly is incomplete");
        }
        for (String script : scripts(application)) {
            if (!new ClassPathResource(resourceDirectory(application) + "/" + script).exists()) {
                throw new IllegalStateException("Application migration is not ready: missing application resource " + script);
            }
        }
    }

    public <T> T withReadyApplication(String application, Supplier<T> connectionOrConfiguration) {
        requireRuntimeReady(application);
        return connectionOrConfiguration.get();
    }

    String resourceDirectory(String application) { return "db/ce-application/" + application(application).id(); }
    String schemaScope() { return productionSource ? "application" : "composition-test"; }

    List<String> scripts(String application) {
        application(application);
        return switch (application) {
            case "commerce" -> List.of("V1__application_platform.sql", "V2__store_domain.sql", "V3__order_domain.sql", "V4__catalog_product.sql", "V5__cart_domain.sql", "V6__customer_domain.sql", "V7__address_domain.sql", "V8__delivery_method.sql", "V9__campaign_domain.sql", "V10__subscription_domain.sql", "V11__fapiao_request.sql", "V12__notification_domain.sql", "V13__care_ticket.sql", "V14__retail_document.sql", "V15__import_export_job.sql", "V16__scheduler_execution.sql", "V17__inventory_projection_compatibility.sql", "V18__compliance_compatibility.sql", "V19__detection_compatibility.sql", "V20__referential_compatibility.sql", "V21__saga_compatibility.sql", "V22__order_ownership.sql", "V23__cart_and_order_line_ownership.sql", "V24__reliable_outbox.sql", "V25__guest_transaction_ownership.sql", "V26__scope_commerce_business_numbers.sql", "V27__saga_instance_ownership.sql", "V28__order_csv_export_scope.sql", "V29__scoped_command_receipt.sql", "V30__atomic_inbox.sql", "V31__order_acceptance_receipt.sql", "V32__order_saga_link.sql", "V33__order_logistics_observation.sql", "V34__checkout_cart_lineage.sql", "V35__checkout_quote_snapshot.sql", "V36__order_checkout_quote.sql");
            case "payment" -> List.of("V1__application_platform.sql", "V2__payment_domain.sql", "V3__psp_message_audit.sql",
                    "V4__payment_and_refund_ownership.sql", "V5__reliable_outbox.sql", "V6__scope_payment_business_numbers.sql", "V7__atomic_inbox.sql");
            case "management" -> List.of("V1__application_platform.sql", "V2__configuration_and_approval.sql",
                    "V3__administrative_governance.sql", "V4__reliable_outbox.sql", "V5__tenant_configuration_drafts.sql", "V6__atomic_inbox.sql");
            case "integration" -> List.of("V1__application_platform.sql", "V2__transport_message_audit.sql", "V3__transport_reconciliation.sql", "V4__reliable_outbox.sql", "V5__atomic_inbox.sql");
            default -> List.of();
        };
    }

    Set<String> tablesAtVersion(String application, int version) {
        var tables = new HashSet<>(Set.of("ce_schema_history", "ce_schema_owner", "outbox_events", "consumed_events",
                "dead_letter_events", "idempotency_records"));
        if ("commerce".equals(application) && version >= 2) tables.addAll(CanonicalMigrationManifest.definition("store-service").domainTables());
        if ("commerce".equals(application) && version >= 3) tables.addAll(CanonicalMigrationManifest.definition("order-service").domainTables());
        if ("commerce".equals(application) && version >= 4) tables.add("products");
        if ("commerce".equals(application) && version >= 5) tables.addAll(Set.of("carts", "cart_items"));
        if ("commerce".equals(application) && version >= 6) tables.addAll(Set.of("customers", "customer_addresses", "customer_consents", "customer_pii_records", "social_bindings"));
        if ("commerce".equals(application) && version >= 7) tables.add("addresss");
        if ("commerce".equals(application) && version >= 8) tables.add("deliverys");
        if ("commerce".equals(application) && version >= 9) tables.add("campaigns");
        if ("commerce".equals(application) && version >= 10) tables.add("subscriptions");
        if ("commerce".equals(application) && version >= 11) tables.add("fapiaos");
        if ("commerce".equals(application) && version >= 12) tables.addAll(Set.of("notifications", "notification_templates"));
        if ("commerce".equals(application) && version >= 13) tables.add("care_tickets");
        if ("commerce".equals(application) && version >= 14) tables.add("retail-documents");
        if ("commerce".equals(application) && version >= 15) tables.add("import-exports");
        if ("commerce".equals(application) && version >= 16) tables.addAll(Set.of("scheduled_jobs", "job_execution_records", "shedlock"));
        if ("commerce".equals(application) && version >= 17) tables.addAll(Set.of("stock", "reservations", "back_in_stock_registrations"));
        if ("commerce".equals(application) && version >= 18) tables.addAll(Set.of("compliance_rules", "compliance_blacklist", "compliance_checks"));
        if ("commerce".equals(application) && version >= 19) tables.addAll(Set.of("detection_rules", "detection_whitelists", "device_fingerprints", "risk_checks"));
        if ("commerce".equals(application) && version >= 20) tables.addAll(Set.of("referential", "referential_entries", "code_tables", "code_items"));
        if ("commerce".equals(application) && version >= 21) tables.addAll(Set.of("saga_definitions", "saga_instances", "saga_steps"));
        if ("commerce".equals(application) && version >= 22) tables.add("order_ownership");
        if ("commerce".equals(application) && version >= 23) tables.addAll(Set.of("cart_ownership", "order_line_stock_snapshot"));
        if ("commerce".equals(application) && version >= 27) tables.add("saga_instance_ownership");
        if ("commerce".equals(application) && version >= 28) tables.add("order_csv_export_scope");
        if ("commerce".equals(application) && version >= 29) tables.add("scoped_command_receipt");
        if ("commerce".equals(application) && version >= 32) tables.add("order_saga_link");
        if ("commerce".equals(application) && version >= 33) tables.add("order_logistics_observation");
        if ("commerce".equals(application) && version >= 34) tables.add("checkout_cart_lineage");
        if ("commerce".equals(application) && version >= 35) tables.add("checkout_quote_snapshot");
        if ("commerce".equals(application) && version >= 36) tables.add("order_checkout_quote");
        if ("payment".equals(application) && version >= 2) tables.addAll(Set.of("payments", "refunds", "payment_rules", "reconciliation_records"));
        if ("payment".equals(application) && version >= 3) tables.add("message_audits");
        if ("payment".equals(application) && version >= 4) tables.addAll(Set.of("payment_ownership", "refund_ownership"));
        if ("management".equals(application) && version >= 2) tables.addAll(Set.of("config_entries", "feature_flags", "compliance_rules", "approval_chains", "approval_instances", "approval_steps", "config_history"));
        if ("management".equals(application) && version >= 3) tables.addAll(Set.of("admin_audit_logs", "roles", "permissions", "role_permissions"));
        if ("management".equals(application) && version >= 5) tables.add("config_entry_ownership");
        if ("integration".equals(application) && version >= 2) tables.add("message_audits");
        if ("integration".equals(application) && version >= 3) tables.addAll(Set.of("reconciliation_tasks", "reconciliation_discrepancies"));
        int inboxVersion = switch (application) { case "commerce" -> 30; case "payment" -> 7; case "management" -> 6; default -> 5; };
        if (version >= inboxVersion) tables.add("inbox_aggregate_versions");
        return Set.copyOf(tables);
    }

    private static void unique(Map<String, String> map, String key, String owner) {
        if (map.putIfAbsent(key, owner) != null) throw new IllegalStateException("Duplicate ownership assignment: " + key);
    }

    private static Set<String> list(Properties properties, String prefix) {
        var values = new LinkedHashSet<String>();
        for (int i = 0; properties.containsKey(prefix + "[" + i + "]"); i++) {
            String value = properties.getProperty(prefix + "[" + i + "]");
            if (value == null || value.isBlank() || !values.add(value)) throw new IllegalStateException("Invalid/duplicate manifest entry: " + prefix);
        }
        return Set.copyOf(values);
    }
}
