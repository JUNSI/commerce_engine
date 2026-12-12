package com.deepcommerce.compliance;

import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import com.deepcommerce.compliance.domain.entity.BlacklistEntry;
import com.deepcommerce.compliance.domain.entity.ComplianceRule;
import com.deepcommerce.compliance.domain.repository.BlacklistEntryRepository;
import com.deepcommerce.compliance.domain.repository.ComplianceCheckRepository;
import com.deepcommerce.compliance.domain.repository.ComplianceRuleRepository;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComplianceCheckServiceTest {
    @Mock private ComplianceCheckRepository checks;
    @Mock private ComplianceRuleRepository rules;
    @Mock private BlacklistEntryRepository blacklist;
    @Mock private OutboxWriter outbox;
    @Spy private ObjectMapper json = new ObjectMapper();
    @InjectMocks private ComplianceCheckService service;

    @Test
    void shouldSaveRuleWithRequestedCodeAndSeverity() {
        when(rules.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var rule = service.createRule("RULE001", "AGE", "age_restriction", "block", true);

        assertThat(rule.getRuleCode()).isEqualTo("RULE001");
        assertThat(rule.getRuleType()).isEqualTo("AGE");
        assertThat(rule.getExpression()).isEqualTo("age_restriction");
        assertThat(rule.getSeverity()).isEqualTo("block");
        assertThat(rule.getActive()).isTrue();
        verify(rules).save(rule);
    }

    @Test
    void shouldRecordBlockingPurchaseLimitInCheckAndOutbox() throws Exception {
        ComplianceRule rule = new ComplianceRule();
        rule.setId(42L);
        rule.setRuleCode("MAX_QTY");
        rule.setExpression("purchase_limit");
        rule.setSeverity("block");
        when(rules.findByActive(true)).thenReturn(List.of(rule));
        when(checks.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var check = service.check(Map.of("orderId", "test-order", "customerId", "test-customer",
                "channel", "WEB", "items", List.of(Map.of("qty", 8), Map.of("qty", 3))));

        assertThat(check.getPassed()).isFalse();
        assertThat(check.getRuleVersion()).isEqualTo("42");
        assertThat(json.readTree(check.getResultJson()).at("/violations/0/ruleCode").asText()).isEqualTo("MAX_QTY");
        var payload = ArgumentCaptor.forClass(String.class);
        verify(outbox).enqueue(eq("compliance"), eq(check.getCheckNo()), eq("compliance.checked.v1"),
                payload.capture(), eq("compliance.events"));
        assertThat(json.readTree(payload.getValue()).at("/passed").asBoolean(true)).isFalse();
    }

    @Test
    void shouldApplyCustomerBlacklistWhenIdentityCheckIsRequired() {
        BlacklistEntry entry = new BlacklistEntry();
        entry.setType("customer");
        entry.setValue("test-customer");
        entry.setReason("test reason");
        when(blacklist.findByExpiryAtAfter(any())).thenReturn(List.of(entry));

        var result = service.identityCheck("test-customer", "CN");

        assertThat(result).containsEntry("required", true).containsEntry("passed", false)
                .containsEntry("violations", List.of("identity.blacklisted: test reason"));
    }

    @Test
    void shouldPropagateRequiredOutboxWriteFailure() {
        when(checks.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(outbox.enqueue(eq("compliance"), anyString(), eq("compliance.checked.v1"),
                anyString(), eq("compliance.events"))).thenThrow(new IllegalStateException("test Outbox write failed"));

        assertThatThrownBy(() -> service.check(Map.of("orderId", "test-order")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Required Outbox event could not be enqueued")
                .hasRootCauseMessage("test Outbox write failed");
    }
}
