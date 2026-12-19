package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.client.ApprovalAdminClient;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.web.ResponseStatusExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Set;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ApprovalBffBoundaryTest {
    @Mock ApprovalAdminClient client;
    @Mock AuditService audit;
    @InjectMocks AdminController controller;

    @Test
    void legacyAdminActionsCannotClaimSuccessEvenAgainstAnOlderServer() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ResponseStatusExceptionHandler()).build();
        UserContext.set(UserContext.builder().userId("author").roles(Set.of("sys_admin")).build());
        try {
            for (var action : Set.of("submit", "review", "approve", "reject")) {
                mvc.perform(post("/admin/api/v1/approvals/1/" + action)
                                .contentType("application/json").content("{\"actor\":\"reviewer\",\"action\":\"pass\"}"))
                        .andExpect(status().isForbidden());
            }
            verifyNoInteractions(client, audit);
        } finally {
            UserContext.clear();
        }
    }
}
