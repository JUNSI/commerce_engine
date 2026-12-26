package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.web.exception.GlobalExceptionHandler;
import com.deepcommerce.common.web.idempotency.Idempotent;
import com.deepcommerce.common.web.idempotency.IdempotentAspect;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CheckoutHttpErrorsTest {
    @RestController
    static class Checkout {
        @PostMapping("/checkout")
        @Idempotent
        public String submit() {
            throw new AssertionError("Rejected request reached checkout");
        }
    }

    private MockMvc mvc;
    private final IdempotencyRecordRepository records = mock(IdempotencyRecordRepository.class);

    @BeforeEach
    void setup() {
        TransactionScopeContext.clear();
        var proxy = new AspectJProxyFactory(new Checkout());
        proxy.addAspect(new IdempotentAspect(records, new ObjectMapper(), mock(PlatformTransactionManager.class)));
        Checkout controller = proxy.getProxy();
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void clear() {
        TransactionScopeContext.clear();
    }

    @Test
    void missingKey() throws Exception {
        mvc.perform(post("/checkout")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("400"));
        verifyNoInteractions(records);
    }

    @Test
    void missingVerifiedScope() throws Exception {
        mvc.perform(post("/checkout").header("Idempotency-Key", "k").principal(() -> "buyer"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("403"));
        verifyNoInteractions(records);
    }

    @Test
    void receiptMismatch() throws Exception {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("Tenant").maisonId("A")
                .marketId("CN").sellingEntityId("retail").build());
        when(records.findByIdempotencyKey("k")).thenReturn(Optional.of(new IdempotencyRecord()));
        mvc.perform(post("/checkout").header("Idempotency-Key", "k").principal(() -> "buyer"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("409"));
    }
}
