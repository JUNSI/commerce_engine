package com.deepcommerce.common.web.quota;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TenantQuotaFilterTest {

    @AfterEach
    void clear() {
        TransactionScopeContext.clear();
    }

    private TenantQuotaFilter filter(boolean enabled, long limit) {
        TenantQuotaFilter filter = new TenantQuotaFilter();
        ReflectionTestUtils.setField(filter, "enabled", enabled);
        ReflectionTestUtils.setField(filter, "requestsPerMinute", limit);
        ReflectionTestUtils.setField(filter, "maxTenants", 100);
        return filter;
    }

    @Test
    void rejectsWhenTenantQuotaExceededAndIsolatesOtherTenants() throws Exception {
        TenantQuotaFilter filter = filter(true, 2);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").build());

        AtomicInteger passed = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/orders"), res, (rq, rs) -> passed.incrementAndGet());
            assertEquals(200, res.getStatus());
        }
        MockHttpServletResponse rejected = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/orders"), rejected, (rq, rs) -> passed.incrementAndGet());
        assertEquals(429, rejected.getStatus());
        assertTrue(rejected.getContentAsString().contains("TENANT_QUOTA_EXCEEDED"));
        assertEquals(2, passed.get());

        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-b").build());
        MockHttpServletResponse other = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/orders"), other, (rq, rs) -> passed.incrementAndGet());
        assertEquals(200, other.getStatus());
        assertEquals(3, passed.get());
    }

    @Test
    void disabledByDefaultPassesAll() throws Exception {
        TenantQuotaFilter filter = filter(false, 1);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").build());
        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/x"), res, (rq, rs) -> { });
            assertEquals(200, res.getStatus());
        }
    }
}
