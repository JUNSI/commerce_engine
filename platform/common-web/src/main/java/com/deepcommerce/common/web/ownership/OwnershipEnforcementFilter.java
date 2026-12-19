package com.deepcommerce.common.web.ownership;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Extracts the trusted transaction ownership scope from incoming requests and binds it to the
 * request thread. The scope is always cleared after the request completes.
 *
 * <p>Modes (D-05 gradual enforcement):</p>
 * <ul>
 *   <li>{@code off} - feature disabled, no binding or rejection.</li>
 *   <li>{@code observe} (default) - bind when present and log missing/invalid scopes.</li>
 *   <li>{@code enforce} - reject protected requests without a valid tenant scope.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OwnershipEnforcementFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(OwnershipEnforcementFilter.class);

    public static final String HEADER_TENANT_ID = "X-CE-Tenant-Id";
    public static final String HEADER_MAISON_ID = "X-CE-Maison-Id";
    public static final String HEADER_MARKET_ID = "X-CE-Market-Id";
    public static final String HEADER_SELLING_ENTITY_ID = "X-CE-Selling-Entity-Id";
    public static final String HEADER_CUSTOMER_ID = "X-CE-Customer-Id";
    public static final String HEADER_SESSION_ID = "X-CE-Session-Id";

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final Pattern PAYMENT_CALLBACK_PATH = Pattern.compile("^/api/v1/payments/[^/]+/callback$");

    @Value("${ce.ownership.mode:observe}")
    private String mode;

    @Autowired(required = false)
    private SiemAuditForwarder siemAudit;

    private void audit(String tenantId, HttpServletRequest http, String outcome, String detail) {
        if (siemAudit == null) {
            return;
        }
        siemAudit.emit(tenantId, http == null ? null : http.getRemoteAddr(), "HTTP_ACCESS", "HTTP",
            http == null ? null : http.getMethod() + " " + http.getRequestURI(), outcome, detail,
            TraceContext.getTraceId().orElse(null));
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest http) || !(response instanceof HttpServletResponse httpResponse)) {
            chain.doFilter(request, response);
            return;
        }

        String effectiveMode = mode == null ? "observe" : mode.trim().toLowerCase(Locale.ROOT);
        if ("off".equals(effectiveMode)) {
            chain.doFilter(request, response);
            return;
        }

        boolean protectedPath = isProtectedPath(http);
        String tenantId = trimToNull(http.getHeader(HEADER_TENANT_ID));
        String maisonId = trimToNull(http.getHeader(HEADER_MAISON_ID));
        String marketId = trimToNull(http.getHeader(HEADER_MARKET_ID));
        String sellingEntityId = trimToNull(http.getHeader(HEADER_SELLING_ENTITY_ID));

        boolean validScope = tenantId != null && valid(tenantId) && validOptional(maisonId)
            && validOptional(marketId) && validOptional(sellingEntityId);

        if (tenantId == null && protectedPath) {
            if ("enforce".equals(effectiveMode)) {
                audit(tenantId, http, "DENY", "TENANT_SCOPE_REQUIRED");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "TENANT_SCOPE_REQUIRED",
                    "Tenant scope is required for this request");
                return;
            }
            log.warn("[Ownership] Missing tenant scope for {} {} (mode={})", http.getMethod(), http.getRequestURI(), effectiveMode);
        } else if (tenantId != null && !validScope) {
            if ("enforce".equals(effectiveMode) && protectedPath) {
                audit(tenantId, http, "DENY", "TENANT_SCOPE_INVALID");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "TENANT_SCOPE_INVALID",
                    "Tenant scope contains an invalid value");
                return;
            }
            log.warn("[Ownership] Invalid tenant scope for {} {} (mode={})", http.getMethod(), http.getRequestURI(), effectiveMode);
        }

        try {
            if (validScope) {
                TransactionScope scope = TransactionScope.builder()
                    .tenantId(tenantId)
                    .maisonId(maisonId)
                    .marketId(marketId)
                    .sellingEntityId(sellingEntityId)
                    .build();
                TransactionScopeContext.set(scope);
                TraceContext.setTenantId(tenantId);
                String channel = trimToNull(http.getHeader("X-Channel"));
                if (channel != null) {
                    TraceContext.setChannel(channel);
                }
                String storeCode = trimToNull(http.getHeader("X-Store-Code"));
                if (storeCode != null) {
                    TraceContext.setStoreCode(storeCode);
                }
                String releaseId = trimToNull(http.getHeader("X-CE-Release-Id"));
                if (releaseId != null) {
                    TraceContext.setReleaseId(releaseId);
                }
            }
            chain.doFilter(request, response);
            int status = httpResponse.getStatus();
            String outcome = status == 401 || status == 403 || status == 429 ? "DENY" : "ALLOW";
            audit(validScope ? tenantId : "unknown", http, outcome, "status=" + status);
        } finally {
            TransactionScopeContext.clear();
            TraceContext.clearScope();
        }
    }

    private boolean isProtectedPath(HttpServletRequest http) {
        String path = http.getRequestURI();
        if (path == null) {
            return false;
        }
        if (path.startsWith("/actuator") || path.equals("/health") || path.startsWith("/health/")
            || path.equals("/error") || path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui")
            || path.startsWith("/callbacks/")
            || path.equals("/admin/api/v1/health")
            || path.startsWith("/admin/api/v1/auth/")) {
            return false;
        }
        if (PAYMENT_CALLBACK_PATH.matcher(path).matches()) {
            return false;
        }
        return true;
    }

    private static boolean validOptional(String value) {
        return value == null || valid(value);
    }

    private static boolean valid(String value) {
        return SAFE_ID.matcher(value).matches();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
