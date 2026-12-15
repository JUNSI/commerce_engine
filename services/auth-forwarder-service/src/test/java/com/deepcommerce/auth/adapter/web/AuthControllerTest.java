package com.deepcommerce.auth.adapter.web;

import com.deepcommerce.auth.application.TokenValidator;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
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
                .andExpect(jsonPath("$.username").doesNotHaveJsonPath());
    }
}
