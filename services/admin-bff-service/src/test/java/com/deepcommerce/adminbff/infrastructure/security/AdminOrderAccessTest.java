package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.domain.entity.OrderStatusHistoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:admin_order_access;MODE=MySQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AdminOrderAccessTest {
    @MockBean VerifiedAdminIdentityClient identities;
    @Autowired MockMvc mvc;
    @Autowired OrderRepository orders;
    @Autowired OrderStatusHistoryRepository history;
    @Autowired AuditLogRepository audit;

    @Test
    void handlerCannotUseBatchAndOperatorCannotMixChannels() throws Exception {
        var web = create("WEB");
        var retail = create("RETAIL");
        long historyBefore = history.count();
        long auditBefore = audit.count();
        when(identities.authenticate("Bearer handler")).thenReturn(caller("sa"));
        when(identities.authenticate("Bearer operator")).thenReturn(caller("ops"));
        String root = "/admin/api/v1/orders";
        var mixed = "[" + web.getId() + "," + retail.getId() + "]";
        var authorized = "[" + web.getId() + "]";
        for (String path : new String[]{"/batch-confirm", "/batch-cancel"}) {
            boolean cancel = path.equals("/batch-cancel");
            mvc.perform(post(root + path).header("Authorization", "Bearer handler")
                            .contentType("application/json").content(cancel ? "{\"ids\":" + authorized + "}" : authorized))
                    .andExpect(status().isForbidden());
            mvc.perform(post(root + path).header("Authorization", "Bearer operator").header("X-Admin-User", "claimed")
                            .contentType("application/json").content(cancel ? "{\"ids\":" + mixed + "}" : mixed))
                    .andExpect(status().isNotFound());
            assertThat(UserContext.get()).isNull();
        }
        mvc.perform(get(root + "/" + retail.getId()).header("Authorization", "Bearer operator"))
                .andExpect(status().isNotFound());
        assertThat(orders.findById(web.getId()).orElseThrow().getStatus()).isEqualTo("DRAFT");
        assertThat(orders.findById(retail.getId()).orElseThrow().getStatus()).isEqualTo("DRAFT");
        assertThat(history.count()).isEqualTo(historyBefore);
        // Both rejected batches must leave a request audit, never a successful order change.
        assertThat(audit.count()).isEqualTo(auditBefore + 2);
        assertThat(audit.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ORDER", "-"))
                .hasSize(2).allSatisfy(entry -> {
                    assertThat(entry.getOperator()).isEqualTo("ops");
                    assertThat(entry.getOperatorId()).isEqualTo("ops");
                    assertThat(entry.getResult()).isEqualTo("FAIL");
                });
        for (var order : new OrderEntity[]{web, retail}) {
            assertThat(history.findByOrderIdOrderByCreatedAtDesc(order.getId())).isEmpty();
            assertThat(audit.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ORDER", order.getId().toString())).isEmpty();
        }
        mvc.perform(post(root + "/batch-confirm").header("Authorization", "Bearer operator")
                        .contentType("application/json").content(authorized))
                .andExpect(status().isOk());
        assertThat(orders.findById(web.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(history.count()).isEqualTo(historyBefore + 1);
        assertThat(audit.count()).isEqualTo(auditBefore + 4);
        assertThat(audit.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ORDER", "-").get(0).getResult())
                .isEqualTo("SUCCESS");
        assertThat(history.findByOrderIdOrderByCreatedAtDesc(web.getId())).singleElement().satisfies(change -> {
            assertThat(change.getOrderId()).isEqualTo(web.getId());
            assertThat(change.getChangedBy()).isEqualTo("ops");
        });
        assertThat(audit.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ORDER", web.getId().toString()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getOperator()).isEqualTo("ops");
                    assertThat(entry.getAction()).isEqualTo("STATUS_CHANGE");
                });
        assertThat(UserContext.get()).isNull();
    }

    private UserContext caller(String role) {
        return UserContext.builder().userId(role).roles(Set.of(role)).channelScope(Set.of("WEB")).build();
    }

    private OrderEntity create(String channel) {
        var row = new OrderEntity();
        row.setOrderNo("access-" + channel);
        row.setChannel(channel);
        row.setStatus("DRAFT");
        return orders.save(row);
    }
}
