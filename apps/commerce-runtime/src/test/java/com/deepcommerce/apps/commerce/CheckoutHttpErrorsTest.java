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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(CheckoutHttpErrorsTest.Config.class)
class CheckoutHttpErrorsTest {
    @Configuration
    static class Storage {
        @Bean IdempotencyRecordRepository records() { return mock(IdempotencyRecordRepository.class); }
        @Bean PlatformTransactionManager transactions() { return mock(PlatformTransactionManager.class); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
    }

    @Configuration
    @EnableWebMvc
    @EnableAspectJAutoProxy
    @Import({Storage.class, IdempotentAspect.class, Checkout.class, GlobalExceptionHandler.class})
    static class Config {}

    @RestController
    static class Checkout {
        @PostMapping("/checkout")
        @Idempotent
        public String submit() {
            throw new AssertionError("Rejected request reached checkout");
        }
    }

    private MockMvc mvc;
    @Autowired IdempotencyRecordRepository records;
    @Autowired WebApplicationContext context;

    @BeforeEach
    void setup() {
        TransactionScopeContext.clear();
        reset(records);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void bearerAloneIsNotAnAuthenticatedPrincipal() throws Exception {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("Tenant").maisonId("A")
                .marketId("CN").sellingEntityId("retail").build());
        mvc.perform(post("/checkout").header("Idempotency-Key", "k").header("Authorization", "Bearer unverified"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("403"));
        verifyNoInteractions(records);
    }

    @Test
    void incompleteScopesCannotReadReceipts() throws Exception {
        for (var builder : java.util.List.of(
                TransactionScope.builder().tenantId("Tenant").marketId("CN").sellingEntityId("retail"),
                TransactionScope.builder().tenantId("Tenant").maisonId("A").sellingEntityId("retail"),
                TransactionScope.builder().tenantId("Tenant").maisonId("A").marketId("CN"),
                TransactionScope.builder().tenantId("default").maisonId("A").marketId("CN").sellingEntityId("retail"))) {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, builder::build);
            TransactionScopeContext.clear();
            mvc.perform(post("/checkout").header("Idempotency-Key", "k").principal(() -> "buyer"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("403"));
        }
        verifyNoInteractions(records);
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
