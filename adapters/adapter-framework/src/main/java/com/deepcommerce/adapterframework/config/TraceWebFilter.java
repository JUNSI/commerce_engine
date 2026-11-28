package com.deepcommerce.adapterframework.config;

import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Servlet filter that extracts traceparent from incoming HTTP requests
 * and populates TraceContext for downstream propagation.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceWebFilter implements Filter {

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        String traceparent = req.getHeader("traceparent");
        if (traceparent != null && !traceparent.isBlank()) {
            String traceId = extractTraceId(traceparent);
            if (traceId != null) {
                TraceContext.setTraceId(traceId);
            }
        } else {
            TraceContext.getOrCreate();
        }

        String tenantId = req.getHeader("X-Tenant-Id");
        if (tenantId != null) {
            TraceContext.setTenantId(tenantId);
        }
        String channel = req.getHeader("X-Channel");
        if (channel != null) {
            TraceContext.setChannel(channel);
        }

        try {
            chain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }

    private String extractTraceId(String traceparent) {
        // traceparent format: 00-<trace-id>-<span-id>-<flags>
        String[] parts = traceparent.split("-");
        if (parts.length >= 2) {
            return parts[1];
        }
        return null;
    }
}
