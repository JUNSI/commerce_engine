package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * Enforces the Group / Maison workspace boundary at the API edge.
 *
 * <p>Group workspaces are governance-only: they may inspect and operate technical,
 * security and resource boundaries (service registry, infrastructure health, audit,
 * RBAC read-only views, integrations governance), but must never read or mutate
 * Maison commercial data (orders, payments, inventory, customers, care, returns,
 * after-sales, traces/AV, runtime sagas, CRM sync, commercial KPIs).</p>
 */
@Slf4j
@Component
public class WorkspaceBoundaryInterceptor implements HandlerInterceptor {

    static final String DENIED_CODE = "WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN";

    private static final List<String> COMMERCIAL_PREFIXES = List.of(
            "/admin/api/v1/orders",
            "/admin/api/v1/payments",
            "/admin/api/v1/inventory",
            "/admin/api/v1/reservations",
            "/admin/api/v1/customers",
            "/admin/api/v1/products",
            "/admin/api/v1/campaigns",
            "/admin/api/v1/stores",
            "/admin/api/v1/care-tickets",
            "/admin/api/v1/returns",
            "/admin/api/v1/after-sales",
            "/admin/api/v1/av",
            "/admin/api/v1/crm",
            "/admin/api/v1/pending-events",
            "/admin/api/v1/dashboard/kpi",
            "/admin/api/v1/search/global"
    );

    private static final List<String> ADAPTER_COMMERCIAL_SEGMENTS = List.of(
            "/handoff", "/cancel", "/reconcile", "/sync-records", "/sync-retry", "/sync-trigger"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            return true;
        }
        if (!ctx.isGroupWorkspace()) {
            return true;
        }
        String path = request.getRequestURI();
        if (isCommercialPath(path)) {
            log.warn("Workspace boundary denied: user={} tenant={} workspace={} attempted {} {}",
                    ctx.getUserId(), ctx.getTenantId(), ctx.getWorkspaceId(), request.getMethod(), path);
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "Workspace access denied [" + DENIED_CODE
                            + "]: Group workspace cannot access Maison commercial data; switch to a Maison workspace");
        }
        return true;
    }

    static boolean isCommercialPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        String normalized = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        for (String prefix : COMMERCIAL_PREFIXES) {
            if (normalized.equals(prefix) || normalized.startsWith(prefix + "/")) {
                return true;
            }
        }
        if (normalized.equals("/admin/api/v1/sagas") || normalized.startsWith("/admin/api/v1/sagas/")) {
            // Saga definition governance is technical; runtime saga instances/timelines/callbacks are commercial.
            return !normalized.equals("/admin/api/v1/sagas/definitions")
                    && !normalized.startsWith("/admin/api/v1/sagas/definitions/");
        }
        if (normalized.startsWith("/admin/api/v1/adapters/")) {
            for (String segment : ADAPTER_COMMERCIAL_SEGMENTS) {
                if (normalized.contains(segment)) {
                    return true;
                }
            }
        }
        return false;
    }
}
