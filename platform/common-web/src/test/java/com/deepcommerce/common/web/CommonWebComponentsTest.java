package com.deepcommerce.common.web;

import com.deepcommerce.common.web.config.SecurityHeadersFilter;
import com.deepcommerce.common.web.dto.Money;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.common.web.exception.GlobalExceptionHandler;
import com.deepcommerce.common.web.interceptor.IdempotencyKeyInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class CommonWebComponentsTest {

    @Test
    void securityHeadersFilterSetsHeaders() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/x");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();
        new SecurityHeadersFilter().doFilter(req, res, (rq, rs) -> called.set(true));
        assertTrue(called.get());
        assertEquals("nosniff", res.getHeader("X-Content-Type-Options"));
        assertEquals("DENY", res.getHeader("X-Frame-Options"));
    }

    @Test
    void resultFactoriesAndMoneyMapping() {
        Result<String> ok = Result.ok("data", "trace");
        assertEquals("200", ok.getCode());
        assertEquals("data", ok.getData());
        assertNotNull(ok.getTimestamp());
        assertEquals("500", Result.fail("boom").getCode());
        assertEquals("400", Result.error("400", "bad", "t").getCode());
        assertEquals("400", Result.<Object>error("400", "bad", (Object) "data").getCode());

        Money money = Money.of("CNY", new BigDecimal("12.50"));
        assertEquals("CNY", money.getCurrency());
        assertEquals("12.50", money.getAmount());
        assertEquals("9.90", Money.of("CNY", "9.90").getAmount());
    }

    @Test
    void pageResultCopiesPageMetadata() {
        PageResult<String> page = PageResult.of(new PageImpl<>(List.of("a", "b"), PageRequest.of(0, 2), 5));
        assertEquals(2, page.getData().size());
        assertEquals(5, page.getTotal());
        assertEquals(0, page.getPage());
        assertEquals(2, page.getSize());
        assertTrue(page.getHasNext());
    }

    @Test
    void exceptionHandlerMapsIllegalArgumentAndState() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        assertEquals(400, handler.handleIllegalArgument(new IllegalArgumentException("bad")).getStatusCode().value());
        assertEquals(409, handler.handleIllegalState(new IllegalStateException("conflict")).getStatusCode().value());
        assertEquals(500, handler.handleException(new RuntimeException("x")).getStatusCode().value());
    }

    @Test
    void idempotencyInterceptorReadsHeaders() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/x");
        req.addHeader(IdempotencyKeyInterceptor.HEADER_NAME, "key-1");
        req.addHeader(IdempotencyKeyInterceptor.REPLAY_HEADER, "true");
        assertTrue(new IdempotencyKeyInterceptor().preHandle(req, new MockHttpServletResponse(), new Object()));
        assertEquals("key-1", req.getAttribute(IdempotencyKeyInterceptor.ATTR_KEY));
        assertEquals("true", req.getAttribute(IdempotencyKeyInterceptor.ATTR_REPLAY));
    }
}
