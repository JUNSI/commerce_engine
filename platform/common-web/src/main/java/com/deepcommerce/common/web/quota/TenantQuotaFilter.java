package com.deepcommerce.common.web.quota;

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
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reserves per-tenant request capacity so a burst from one Maison cannot consume the quota
 * of another. Runs after {@link com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class TenantQuotaFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(TenantQuotaFilter.class);

    @Value("${ce.quota.enabled:false}")
    private boolean enabled;

    @Value("${ce.quota.requests-per-minute:600}")
    private long requestsPerMinute;

    @Value("${ce.quota.max-tenants:1000}")
    private int maxTenants;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private SiemAuditForwarder siemAudit;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!enabled || !(request instanceof HttpServletRequest) || !(response instanceof HttpServletResponse httpResponse)) {
            chain.doFilter(request, response);
            return;
        }
        Optional<TransactionScope> scope = TransactionScopeContext.get();
        if (scope.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        String tenantId = scope.get().getTenantId();
        long limit = Math.max(requestsPerMinute, 1);
        if (!allow(tenantId, limit)) {
            log.warn("[Quota] Tenant {} exceeded request quota {} /min for {} {}", tenantId, limit,
                ((HttpServletRequest) request).getMethod(), ((HttpServletRequest) request).getRequestURI());
            if (siemAudit != null) {
                HttpServletRequest http = (HttpServletRequest) request;
                siemAudit.emit(tenantId, http.getRemoteAddr(), "TENANT_QUOTA", "HTTP",
                    http.getMethod() + " " + http.getRequestURI(), "DENY", "requests-per-minute=" + limit,
                    TraceContext.getTraceId().orElse(null));
            }
            httpResponse.setStatus(429);
            httpResponse.setContentType("application/json");
            httpResponse.setCharacterEncoding(StandardCharsets.UTF_8.name());
            httpResponse.getWriter().write("{\"code\":\"TENANT_QUOTA_EXCEEDED\",\"message\":\"Tenant request quota exceeded\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    boolean allow(String tenantId, long limit) {
        long currentMinute = System.currentTimeMillis() / 60_000L;
        if (windows.size() >= maxTenants && !windows.containsKey(tenantId)) {
            windows.entrySet().removeIf(e -> e.getValue().minute < currentMinute - 1);
        }
        Window window = windows.computeIfAbsent(tenantId, k -> new Window(currentMinute));
        synchronized (window) {
            if (window.minute != currentMinute) {
                window.minute = currentMinute;
                window.count = 0;
            }
            if (window.count >= limit) {
                return false;
            }
            window.count++;
            return true;
        }
    }

    private static final class Window {
        private long minute;
        private long count;

        private Window(long minute) {
            this.minute = minute;
        }
    }
}
