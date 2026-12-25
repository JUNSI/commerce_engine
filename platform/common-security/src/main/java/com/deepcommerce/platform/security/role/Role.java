package com.deepcommerce.platform.security.role;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Canonical admin roles and their default permissions.
 *
 * <p>This enum is the single source of truth for backend endpoint authorization
 * ({@code @RequirePermission}). It must stay aligned with the frontend permission
 * model (admin-console/src/services/permissions.ts).</p>
 */
@Getter
@RequiredArgsConstructor
public enum Role {
    OPS("ops", "OC Operator", union(
            List.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:order:export", "oc:order:bulk",
                    "oc:payment:view", "oc:payment:handle", "oc:inventory:view", "oc:care:view",
                    "oc:customer:view", "oc:customer:mask", "av:view"))),
    OPS_LEAD("ops_lead", "OC Team Lead", union(
            List.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:order:intercept",
                    "oc:order:export", "oc:order:bulk", "oc:payment:view", "oc:payment:handle", "oc:payment:refund",
                    "oc:risk:handle", "oc:inventory:view", "oc:inventory:adjust", "oc:care:view", "oc:care:handle",
                    "oc:customer:view", "oc:customer:mask", "oc:customer:edit",
                    "dc:dashboard:view", "dc:infra:view", "dc:report:view", "dc:report:export",
                    "av:view", "ic:rec:view", "ic:adapter:operate",
                    "sc:approval:view", "sc:approval:handle"),
            policyRead(), policyAuthor(), policyApprover(), policyReleaser())),
    CS("cs", "Customer Service", union(
            List.of("oc:order:view", "oc:care:view", "oc:care:handle", "oc:customer:view", "oc:customer:mask"))),
    CS_EXT("cs_ext", "External CS", union(
            List.of("oc:order:view", "oc:care:view", "oc:customer:view"))),
    FIN("fin", "Finance", union(
            List.of("oc:order:view", "oc:payment:view", "oc:customer:view",
                    "dc:report:view", "dc:infra:view", "dc:report:export", "ic:rec:handle", "ic:rec:view",
                    "oc:order:intercept", "av:view",
                    "sc:approval:view", "sc:approval:handle"),
            policyRead(), policyApprover())),
    ECOMM_MGR("ecom_mgr", "E-commerce Manager", union(
            List.of("oc:order:view", "oc:order:handle", "oc:order:edit",
                    "oc:payment:view", "oc:payment:handle", "oc:inventory:view", "oc:customer:view", "oc:customer:mask",
                    "dc:dashboard:view", "dc:infra:view", "dc:report:view", "dc:report:export", "ic:adapter:operate"),
            policyRead(), policyAuthor(), policyReleaser())),
    RISK_REV("risk_rev", "Risk Reviewer", union(
            List.of("oc:order:view", "oc:risk:handle", "oc:customer:view", "oc:customer:mask"))),
    INTEGRATOR("integrator", "Integrator", union(
            List.of("oc:inventory:view", "ic:adapter:view", "ic:adapter:config", "ic:adapter:operate",
                    "ic:adapter:lifecycle", "ic:adapter:switch",
                    "ic:adapter:probe", "ic:adapter:availability",
                    "ic:mapping:view", "ic:mapping:edit", "ic:dlq:view", "ic:dlq:retry",
                    "ic:cert:manage", "ic:webhook:manage", "ic:rec:handle", "ic:rec:view",
                    "sc:config:view", "sc:config:edit", "sc:config:approve", "av:view",
                    "sc:saga:view", "sc:saga:edit", "sc:saga:approve", "sc:saga:activate",
                    "dp:api:view", "dp:api:playground", "dc:infra:view"))),
    SYS_ADMIN("sys_admin", "System Admin", Set.of("*")),
    SECURITY("security", "Security Officer", union(
            List.of("sc:user:view", "sc:role:view", "sc:audit:view", "sc:audit:export",
                    "sc:review:activate", "ic:cert:manage", "sc:approval:view", "av:view"))),
    AUDITOR("auditor", "Auditor", union(
            List.of("oc:order:view", "oc:payment:view", "oc:inventory:view", "oc:care:view", "oc:customer:view",
                    "ic:adapter:view", "ic:mapping:view", "ic:dlq:view", "av:view", "ic:rec:view",
                    "sc:user:view", "sc:role:view", "sc:config:view", "sc:saga:view", "sc:audit:view", "sc:audit:export",
                    "sc:approval:view",
                    "dc:dashboard:view", "dc:infra:view", "dc:report:view", "dc:report:export"),
            policyRead())),
    STORE_MANAGER("store_manager", "Store Manager", union(
            List.of("oc:order:view", "oc:inventory:view", "oc:store:view", "oc:store:edit",
                    "oc:customer:view", "oc:customer:mask", "dc:dashboard:view", "dc:infra:view"))),
    FRAUD_ANALYST("fraud_analyst", "Fraud Analyst", union(
            List.of("oc:order:view", "oc:customer:view", "oc:customer:mask", "oc:risk:handle",
                    "dc:dashboard:view", "dc:infra:view", "dc:report:view"))),
    SA("sa", "Sales Associate", union(
            List.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:customer:view", "oc:customer:mask",
                    "oc:payment:view", "oc:payment:handle", "oc:inventory:view"))),
    VIEWER("viewer", "Viewer", union(
            List.of("oc:order:view", "oc:payment:view", "oc:care:view", "oc:customer:view",
                    "ic:adapter:view", "ic:mapping:view", "av:view", "ic:rec:view", "dp:api:view",
                    "sc:config:view", "sc:saga:view", "sc:audit:view", "sc:approval:view",
                    "dc:dashboard:view", "dc:infra:view", "dc:report:view"),
            policyRead()));

    private static List<String> policyRead() {
        return List.of("policy:release:read", "policy:release:verify");
    }

    private static List<String> policyAuthor() {
        return List.of("policy:release:create", "policy:release:validate");
    }

    private static List<String> policyApprover() {
        return List.of("policy:release:approve");
    }

    private static List<String> policyReleaser() {
        return List.of("policy:release:prepare", "policy:release:activate",
                "policy:release:revoke", "policy:release:rollback");
    }

    private final String key;
    private final String displayName;
    private final Set<String> defaultPermissions;

    @SafeVarargs
    private static Set<String> union(List<String> base, List<String>... extras) {
        LinkedHashSet<String> values = new LinkedHashSet<>(base);
        for (List<String> extra : extras) {
            values.addAll(extra);
        }
        return Set.copyOf(values);
    }

    public static Role fromKey(String key) {
        for (Role r : values()) {
            if (r.key.equalsIgnoreCase(key)) return r;
        }
        return null;
    }

    public boolean hasPermission(String permissionKey) {
        if (defaultPermissions.contains("*")) return true;
        return defaultPermissions.contains(permissionKey);
    }
}
