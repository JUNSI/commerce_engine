package com.deepcommerce.common.web.ownership;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Extracts TransactionScope from incoming requests and binds to ThreadLocal.
 * Enforcement mode: OFF by default (observation-only), can be enabled via feature flag.
 */
@Component
public class OwnershipEnforcementFilter implements Filter {
    public static final String HEADER_TENANT_ID = "X-CE-Tenant-Id";
    public static final String HEADER_MAISON_ID = "X-CE-Maison-Id";
    public static final String HEADER_MARKET_ID = "X-CE-Market-Id";
    public static final String HEADER_SELLING_ENTITY_ID = "X-CE-Selling-Entity-Id";
    public static final String HEADER_CUSTOMER_ID = "X-CE-Customer-Id";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest http = (HttpServletRequest) request;
        String tenantId = http.getHeader(HEADER_TENANT_ID);
        // TODO: bind to ThreadLocal, log if missing in enforced endpoints
        chain.doFilter(request, response);
    }
}
