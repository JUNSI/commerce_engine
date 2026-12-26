package com.deepcommerce.platform.security.permission;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Canonical permission metadata and step-up policy mirrored in
 * {@code contracts/permissions/catalog.yaml}. The contract is checked by
 * {@code scripts/check_permission_catalog.py} in make harness-check so it cannot drift
 * silently from Role.java, controller annotations, or the frontend permission model.
 */
public final class PermissionCatalog {

    public static final String RISK_HIGH = "HIGH";
    public static final String RISK_MEDIUM = "MEDIUM";
    public static final String RISK_LOW = "LOW";

    private static final Set<String> HIGH_RISK = Set.of(
        "dc:report:export",
        "ic:adapter:config",
        "ic:adapter:lifecycle",
        "ic:adapter:switch",
        "ic:cert:manage",
        "ic:dlq:retry",
        "ic:webhook:manage",
        "oc:order:bulk",
        "oc:order:export",
        "oc:order:intercept",
        "oc:payment:refund",
        "policy:release:activate",
        "policy:release:approve",
        "policy:release:prepare",
        "policy:release:revoke",
        "policy:release:rollback",
        "sc:audit:export",
        "sc:config:approve",
        "sc:review:activate",
        "sc:role:edit");

    private static final Set<String> MEDIUM_RISK = Set.of(
        "dp:api:playground",
        "ic:adapter:availability",
        "ic:adapter:operate",
        "ic:adapter:probe",
        "ic:mapping:edit",
        "ic:rec:handle",
        "oc:care:handle",
        "oc:customer:edit",
        "oc:customer:mask",
        "oc:inventory:adjust",
        "oc:inventory:handle",
        "oc:order:edit",
        "oc:order:handle",
        "oc:payment:handle",
        "oc:risk:handle",
        "oc:store:edit",
        "policy:release:create",
        "policy:release:validate",
        "sc:approval:handle",
        "sc:config:edit",
        "sc:saga:edit");

    private PermissionCatalog() {}

    public static boolean requiresStepUp(String permissionExpression) {
        if (permissionExpression == null || permissionExpression.isBlank()) {
            return false;
        }
        for (String candidate : permissionExpression.split("\\|")) {
            if (HIGH_RISK.contains(candidate.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static boolean requiresStepUpKey(String permissionKey) {
        return permissionKey != null && HIGH_RISK.contains(permissionKey.trim().toLowerCase(Locale.ROOT));
    }

    public static String riskOf(String permissionKey) {
        String key = permissionKey == null ? "" : permissionKey.trim().toLowerCase(Locale.ROOT);
        if (HIGH_RISK.contains(key)) return RISK_HIGH;
        if (MEDIUM_RISK.contains(key)) return RISK_MEDIUM;
        return RISK_LOW;
    }

    public static String moduleOf(String permissionKey) {
        if (permissionKey == null || permissionKey.isBlank()) return "general";
        int idx = permissionKey.lastIndexOf(':');
        return idx > 0 ? permissionKey.substring(0, idx) : "general";
    }

    public static Set<String> highRiskPermissions() {
        return Set.copyOf(new LinkedHashSet<>(HIGH_RISK));
    }
}
