package com.deepcommerce.auth.adapter.web;

import com.deepcommerce.auth.application.TokenValidator;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest {
    @Test
    void verifiesSubjectWithoutInventingAnOptionalUsername() throws Exception {
        var validator = mock(TokenValidator.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(validator)).build();
        when(validator.validate("fixture")).thenReturn(TokenValidator.ValidationResult.ok(
                "synthetic-user", null, List.of(), Set.of(), Set.of(), Set.of()));

        mvc.perform(post("/auth/verify").header("Authorization", "fixture"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.sub").value("synthetic-user"))
                .andExpect(jsonPath("$.username").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.active_transaction_scope").doesNotHaveJsonPath());
    }

    @Test
    void exposesOnlyTheScopeReturnedByTheVerifiedIdentity() throws Exception {
        var validator = mock(TokenValidator.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(validator)).build();
        var scope = AdminActiveScope.decode(Map.of("tenant", "aa", "maison", "bb", "market", "CN", "seller", "cc"));
        when(validator.validate("fixture")).thenReturn(TokenValidator.ValidationResult.ok(
                "synthetic-user", null, List.of(), Set.of(), Set.of(), Set.of(), scope));

        mvc.perform(post("/auth/verify").header("Authorization", "fixture").header("X-Tenant", "other-tenant"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active_transaction_scope.tenant").value("aa"))
                .andExpect(jsonPath("$.active_transaction_scope.maison").value("bb"))
                .andExpect(jsonPath("$.active_transaction_scope.market").value("CN"))
                .andExpect(jsonPath("$.active_transaction_scope.seller").value("cc"));
    }
}
