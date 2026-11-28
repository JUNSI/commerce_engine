package com.deepcommerce.platform.security.role;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Set;

/**
 * 11 canonical roles aligned with F-06 v1.4.
 */
@Getter
@RequiredArgsConstructor
public enum Role {
    OPS("ops", "OC Operator", Set.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:order:export", "oc:order:bulk",
            "oc:payment:view", "oc:inventory:view", "oc:care:view", "oc:customer:view", "oc:customer:mask")),
    OPS_LEAD("ops_lead", "OC Team Lead", Set.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:order:intercept",
            "oc:order:export", "oc:order:bulk", "oc:payment:view", "oc:payment:refund",
            "oc:inventory:view", "oc:inventory:adjust", "oc:care:view", "oc:care:handle",
            "oc:customer:view", "oc:customer:mask", "oc:customer:edit", "dc:dashboard:view", "dc:report:view", "dc:report:export")),
    CS("cs", "Customer Service", Set.of("oc:order:view", "oc:care:view", "oc:care:handle", "oc:customer:view", "oc:customer:mask")),
    CS_EXT("cs_ext", "External CS", Set.of("oc:order:view", "oc:care:view", "oc:customer:view")),
    FIN("fin", "Finance", Set.of("oc:order:view", "oc:payment:view", "oc:customer:view",
            "dc:report:view", "dc:report:export", "ic:rec:handle", "oc:order:intercept")),
    ECOMM_MGR("ecom_mgr", "E-commerce Manager", Set.of("oc:order:view", "oc:order:handle", "oc:order:edit",
            "oc:payment:view", "oc:inventory:view", "oc:customer:view", "oc:customer:mask",
            "dc:dashboard:view", "dc:report:view", "dc:report:export")),
    RISK_REV("risk_rev", "Risk Reviewer", Set.of("oc:order:view", "oc:customer:view", "oc:customer:mask")),
    INTEGRATOR("integrator", "Integrator", Set.of("oc:inventory:view", "ic:adapter:view", "ic:adapter:config",
            "ic:adapter:switch", "ic:mapping:view", "ic:mapping:edit", "ic:dlq:view", "ic:dlq:retry",
            "ic:cert:manage", "ic:webhook:manage", "ic:rec:handle", "sc:config:view", "sc:config:edit",
            "dp:api:view", "dp:api:playground")),
    SYS_ADMIN("sys_admin", "System Admin", Set.of("*")),
    SECURITY("security", "Security Officer", Set.of("sc:user:view", "sc:role:view", "sc:audit:view",
            "sc:review:activate", "ic:cert:manage")),
    AUDITOR("auditor", "Auditor", Set.of("oc:order:view", "oc:payment:view", "oc:inventory:view",
            "oc:care:view", "oc:customer:view", "ic:adapter:view", "ic:mapping:view", "ic:dlq:view",
            "sc:user:view", "sc:role:view", "sc:config:view", "sc:audit:view", "sc:audit:export",
            "dc:dashboard:view", "dc:report:view", "dc:report:export")),
    STORE_MANAGER("store_manager", "Store Manager", Set.of("oc:order:view", "oc:inventory:view", "oc:store:view", "oc:store:edit",
            "oc:customer:view", "oc:customer:mask", "dc:dashboard:view")),
    FRAUD_ANALYST("fraud_analyst", "Fraud Analyst", Set.of("oc:order:view", "oc:customer:view", "oc:customer:mask",
            "dc:dashboard:view", "dc:report:view")),
    SA("sa", "Sales Associate", Set.of("oc:order:view", "oc:order:handle", "oc:order:edit", "oc:customer:view", "oc:customer:mask",
            "oc:payment:view", "oc:inventory:view"));

    private final String key;
    private final String displayName;
    private final Set<String> defaultPermissions;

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
