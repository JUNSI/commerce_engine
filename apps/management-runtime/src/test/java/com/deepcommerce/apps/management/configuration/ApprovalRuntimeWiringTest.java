package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.apps.management.configuration.ConfigurationReviewSource.*;
import com.deepcommerce.configuration.application.service.ReviewBaseline;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.*;
import com.deepcommerce.configuration.domain.repository.ApprovalInstanceRepository;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(classes = ManagementRuntimeApplication.class, properties = {
        "spring.main.web-application-type=servlet",
        "spring.config.name=management-runtime",
        "spring.cloud.discovery.enabled=false", "spring.cloud.consul.enabled=false",
        "ce.configuration-drafts.http.enabled=true", "ce.configuration-drafts.approvals.enabled=true",
        "ce.management.operator-assignments.drafts.enabled=true",
        "ce.management.operator-assignments.drafts.grants[0].subject=operator",
        "ce.management.operator-assignments.drafts.grants[0].tenant=T1",
        "ce.management.operator-assignments.drafts.grants[0].maison=M1",
        "ce.management.operator-assignments.drafts.grants[1].subject=reviewer",
        "ce.management.operator-assignments.drafts.grants[1].tenant=T1",
        "ce.management.operator-assignments.drafts.grants[1].maison=M1"
})
@ActiveProfiles("management-api")
class ApprovalRuntimeWiringTest {
    private static final String API = "/internal/management/configuration-drafts";
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-management-alpine");

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry properties) {
        properties.add("CE_MANAGEMENT_DB_URL", mysql::getJdbcUrl);
        properties.add("CE_MANAGEMENT_DB_USER", mysql::getUsername);
        properties.add("CE_MANAGEMENT_DB_PASSWORD", mysql::getPassword);
        properties.add("CE_MANAGEMENT_MQ_HOST", broker::getHost);
        properties.add("CE_MANAGEMENT_MQ_PORT", broker::getAmqpPort);
        properties.add("CE_MANAGEMENT_MQ_USER", broker::getAdminUsername);
        properties.add("CE_MANAGEMENT_MQ_PASSWORD", broker::getAdminPassword);
    }

    @Autowired RabbitAdmin topology;
    @Autowired JdbcTemplate jdbc;
    @MockBean VerifiedAdminIdentityClient identities;
    @Autowired WebApplicationContext context;
    @Autowired ConfigEntryRepository entries;

    @MockBean ConfigurationReviewSource reviews;
    @MockBean ReviewBaseline baselines;
    @Autowired ApprovalInstanceRepository approvals;
    @Autowired ObjectMapper mapper;

    @Test
    void approvedReceiptRequiresCurrentValidationAndIndependentVerifiedSubject() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        long initialCount = approvals.count();
        when(identities.authenticate("Bearer writer")).thenReturn(user("operator", "T1", "integrator"));
        when(identities.authenticate("Bearer other")).thenReturn(user("operator", "T2", "integrator"));
        when(identities.authenticate("Bearer reviewer")).thenReturn(user("reviewer", "T1", "auditor"));
        when(identities.authenticate("Bearer wrong-role")).thenReturn(user("reviewer", "T1", "sys_admin"));
        var created = mvc.perform(post(API).header("Authorization", "Bearer writer").header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"key\":\"payment\",\"value\":\"v1\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        long id = mapper.readTree(created.getContentAsString()).at("/data/id").longValue();
        String path = API + "/" + id + "/approvals";
        var submit = "{\"expectedVersion\":0}";
        mvc.perform(command(path, "other", submit).header("X-CE-Tenant-Id", "T1"))
                .andExpect(status().isForbidden());
        mvc.perform(command(path, "writer", "{\"initiator\":\"someone-else\",\"expectedVersion\":0}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(reviews, baselines);
        mvc.perform(command(path, "writer", submit)).andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertThat(approvals.count()).isEqualTo(initialCount);
        verifyNoInteractions(reviews);
        var live = new java.util.concurrent.atomic.AtomicReference<>("r2");
        when(baselines.lockReviewBaseline("T1", "M1")).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return live.get();
        });
        mvc.perform(command(path, "writer", submit)).andExpect(status().isServiceUnavailable());
        assertThat(approvals.count()).isEqualTo(initialCount);
        when(reviews.lockCurrent(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            Target target = invocation.getArgument(0);
            assertThat(target.scope().tenant().value()).isEqualTo("T1");
            assertThat(target.key()).isEqualTo("payment");
            assertThat(target.contentSha256()).isEqualTo(ManagementApprovalAuthority.digest(entries.findById(id).orElseThrow()));
            return Optional.of(review(target, "r1"));
        });
        mvc.perform(command(path, "writer", submit)).andExpect(status().isConflict());
        assertThat(approvals.count()).isEqualTo(initialCount);
        live.set("r1");
        var response = mvc.perform(command(path, "writer", submit)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.lockKey").doesNotExist()).andReturn().getResponse();
        String number = mapper.readTree(response.getContentAsString()).at("/data/number").textValue();
        String decide = path + "/" + number + "/decisions";
        String vote = "{\"expectedStep\":0,\"action\":\"APPROVE\"}";
        mvc.perform(command(decide, "writer", vote)).andExpect(status().isForbidden());
        mvc.perform(command(decide, "wrong-role", vote)).andExpect(status().isForbidden());
        mvc.perform(command(decide, "reviewer", "{\"expectedStep\":0,\"action\":\"APPROVE\",\"actor\":\"operator\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(command(decide, "reviewer", "{\"expectedStep\":0,\"action\":\"PUBLISH\"}"))
                .andExpect(status().isBadRequest());
        live.set("r2");
        mvc.perform(command(decide, "reviewer", vote)).andExpect(status().isConflict());
        assertThat(approvals.findByInstanceNo(number).orElseThrow().getStatus()).isEqualTo("PENDING");
        live.set("r1");
        mvc.perform(command(decide, "reviewer", vote)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        mvc.perform(command(decide, "reviewer", vote)).andExpect(status().isConflict());
        assertThat(approvals.count()).isEqualTo(initialCount + 1);
        assertThat(approvals.findByInstanceNo(number).orElseThrow().getInitiator()).isEqualTo("operator");
    }

    @Test
    void editingTheDraftInvalidatesAnOutstandingDecisionEvenWhenValidationPassesAgain() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(identities.authenticate("Bearer writer")).thenReturn(user("operator", "T1", "integrator"));
        when(identities.authenticate("Bearer reviewer")).thenReturn(user("reviewer", "T1", "auditor"));
        when(baselines.lockReviewBaseline("T1", "M1")).thenReturn("r1");
        when(reviews.lockCurrent(any())).thenAnswer(invocation ->
                Optional.of(review(invocation.getArgument(0), "r1")));
        var created = mvc.perform(command(API, "writer", "{\"key\":\"refund\",\"value\":\"v1\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        long id = mapper.readTree(created.getContentAsString()).at("/data/id").longValue();
        String path = API + "/" + id + "/approvals";
        var submitted = mvc.perform(command(path, "writer", "{\"expectedVersion\":0}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        String number = mapper.readTree(submitted.getContentAsString()).at("/data/number").textValue();
        mvc.perform(put(API + "/" + id).header("Authorization", "Bearer writer").header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"expectedVersion\":0,\"value\":\"v2\"}"))
                .andExpect(status().isOk());
        mvc.perform(command(path + "/" + number + "/decisions", "reviewer",
                        "{\"expectedStep\":0,\"action\":\"APPROVE\"}"))
                .andExpect(status().isConflict());
        mvc.perform(command(path, "writer", "{\"expectedVersion\":1}")).andExpect(status().isCreated());
        assertThat(approvals.findByInstanceNo(number).orElseThrow().getStatus()).isEqualTo("SUPERSEDED");
    }

    @Test
    void competingDecisionsCommitOneConsistentReceiptWithoutPublishing() throws Exception {
        assertThat(context.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(topology.getQueueInfo("dlq.domain.events")).isNotNull();
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(identities.authenticate("Bearer writer")).thenReturn(user("operator", "T1", "integrator"));
        when(identities.authenticate("Bearer reviewer")).thenReturn(user("reviewer", "T1", "auditor"));
        when(baselines.lockReviewBaseline("T1", "M1")).thenReturn("r1");
        when(reviews.lockCurrent(any())).thenAnswer(invocation ->
                Optional.of(review(invocation.getArgument(0), "r1")));
        var created = mvc.perform(command(API, "writer", """
                        {"key":"concurrent","value":"draft"}
                        """)).andExpect(status().isCreated()).andReturn().getResponse();
        long id = mapper.readTree(created.getContentAsByteArray()).at("/data/id").longValue();
        String path = API + "/" + id + "/approvals";
        var submitted = mvc.perform(command(path, "writer", """
                        {"expectedVersion":0}
                        """)).andExpect(status().isCreated()).andReturn().getResponse();
        String number = mapper.readTree(submitted.getContentAsByteArray()).at("/data/number").textValue();
        String decision = path + "/" + number + "/decisions";
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var attempts = List.of("APPROVE", "REJECT").stream().map(action -> pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                var response = mvc.perform(command(decision, "reviewer", """
                                {"expectedStep":0,"action":"%s"}
                                """.formatted(action))).andReturn().getResponse();
                if (response.getStatus() == 409) return "CONFLICT";
                assertThat(response.getStatus()).isEqualTo(200);
                var receipt = mapper.readTree(response.getContentAsByteArray()).path("data");
                assertThat(receipt.path("number").asText()).isEqualTo(number);
                String expected = action.equals("APPROVE") ? "APPROVED" : "REJECTED";
                assertThat(receipt.path("status").asText()).isEqualTo(expected);
                return expected;
            })).toList();
            var outcomes = List.of(attempts.get(0).get(30, TimeUnit.SECONDS), attempts.get(1).get(30, TimeUnit.SECONDS));
            var stored = approvals.findByInstanceNo(number).orElseThrow();
            assertThat(stored.getStatus()).isIn("APPROVED", "REJECTED");
            assertThat(outcomes).containsExactlyInAnyOrder("CONFLICT", stored.getStatus());
            assertThat(stored.getResult()).isEqualTo(stored.getStatus());
            assertThat(jdbc.queryForList("""
                    SELECT action FROM approval_steps
                    WHERE instance_id=? AND step_order=0 AND assignee='reviewer'
                      AND status=action AND decided_at IS NOT NULL
                    """, String.class, stored.getId())).containsExactly(stored.getStatus());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM config_history WHERE approval_instance_no=?",
                    Integer.class, number)).isZero();
            assertThat(entries.findById(id).orElseThrow().getVersion()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder command(
            String path, String token, String json) {
        return post(path).header("Authorization", "Bearer " + token).header("X-Channel", "ADMIN")
                .contentType("application/json").content(json);
    }

    private static UserContext user(String subject, String tenant, String role) {
        return UserContext.builder().userId(subject).roles(Set.of(role)).activeTransactionScope(
                TransactionScope.builder().tenantId(tenant).maisonId("M1").marketId("CN")
                        .sellingEntityId("shared-seller").build()).build();
    }

    private static Review review(Target target, String validated) {
        return new Review(target, validated, true, "b".repeat(64), "payment",
                List.of(new Stage("auditor", null, 24)), Set.of(
                new Grant("operator", Operation.SUBMIT, "integrator", Set.of()),
                new Grant("operator", Operation.APPROVE, "integrator", Set.of()),
                new Grant("reviewer", Operation.APPROVE, "auditor", Set.of()),
                new Grant("reviewer", Operation.REJECT, "auditor", Set.of())));
    }
}
