package com.deepcommerce.adapterframework.config;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Servlet filter that extracts traceparent and trusted tenant headers from incoming HTTP requests
 * and populates TransactionScopeContext/TraceContext for downstream propagation.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceWebFilter implements Filter {

    private static final Pattern TENANT_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Value("${ce.ownership.mode:observe}")
    private String ownershipMode;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        try {
            HttpServletRequest req = (HttpServletRequest) request;
            String traceparent = req.getHeader("traceparent");
            if (traceparent != null && !traceparent.isBlank()) {
                String traceId = extractTraceId(traceparent);
                if (traceId != null) {
                    TraceContext.setTraceId(traceId);
                } else {
                    TraceContext.getOrCreate();
                }
            } else {
                TraceContext.getOrCreate();
            }

            String tenantId = firstNonBlank(
                    req.getHeader("X-CE-Tenant-Id"),
                    req.getHeader("X-Tenant-Id"));
            if (tenantId != null) {
                if (TENANT_ID_PATTERN.matcher(tenantId).matches()) {
                    TraceContext.setTenantId(tenantId);
                    TransactionScope scope = TransactionScope.builder()
                            .tenantId(tenantId)
                            .maisonId(validOptional(req.getHeader("X-CE-Maison-Id")))
                            .marketId(validOptional(req.getHeader("X-CE-Market-Id")))
                            .sellingEntityId(validOptional(req.getHeader("X-CE-Selling-Entity-Id")))
                            .build();
                    TransactionScopeContext.set(scope);
                } else if ("enforce".equals(effectiveMode())) {
                    log.warn("[Trace] Rejecting request with malformed tenant id");
                    writeError((HttpServletResponse) response, HttpServletResponse.SC_FORBIDDEN,
                            "TENANT_SCOPE_INVALID", "Tenant scope contains an invalid value");
                    return;
                } else {
                    log.warn("[Trace] Ignoring malformed tenant id (mode={})", effectiveMode());
                }
            }
            String channel = req.getHeader("X-Channel");
            if (channel != null) {
                TraceContext.setChannel(channel);
            }
            String storeCode = firstNonBlank(req.getHeader("X-Store-Code"));
            if (storeCode != null) {
                TraceContext.setStoreCode(storeCode);
            }
            String releaseId = firstNonBlank(req.getHeader("X-CE-Release-Id"));
            if (releaseId != null) {
                TraceContext.setReleaseId(releaseId);
            }

            chain.doFilter(request, response);
        } finally {
            TransactionScopeContext.clear();
            TraceContext.clear();
        }
    }

    private String effectiveMode() {
        return ownershipMode == null ? "observe" : ownershipMode.trim().toLowerCase(Locale.ROOT);
    }

    private String extractTraceId(String traceparent) {
        // traceparent format: 00-<trace-id>-<span-id>-<flags>
        String[] parts = traceparent.split("-");
        if (parts.length >= 2) {
            return parts[1];
        }
        return null;
    }

    private static String validOptional(String value) {
        String trimmed = firstNonBlank(value);
        return trimmed != null && TENANT_ID_PATTERN.matcher(trimmed).matches() ? trimmed : null;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return null;
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
