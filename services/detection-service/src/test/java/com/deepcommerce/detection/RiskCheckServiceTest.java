package com.deepcommerce.detection;

import com.deepcommerce.detection.application.service.RiskCheckService;
import com.deepcommerce.detection.domain.entity.DetectionRule;
import com.deepcommerce.detection.domain.repository.DetectionRuleRepository;
import com.deepcommerce.detection.domain.repository.RiskCheckRepository;
import com.deepcommerce.detection.domain.repository.WhitelistEntryRepository;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiskCheckServiceTest {
    @Mock private RiskCheckRepository checks;
    @Mock private DetectionRuleRepository rules;
    @Mock private WhitelistEntryRepository whitelist;
    @Mock private OutboxWriter outbox;
    @Spy private ObjectMapper json = new ObjectMapper();
    @InjectMocks private RiskCheckService service;

    @Test
    void shouldSaveRuleWithRequestedConditionAndPriority() {
        when(rules.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var rule = service.createRule("RULE001", "amount>1000", "BLOCK", 100, 1, true);

        assertThat(rule.getName()).isEqualTo("RULE001");
        assertThat(rule.getConditionExpr()).isEqualTo("amount>1000");
        assertThat(rule.getAction()).isEqualTo("BLOCK");
        assertThat(rule.getScore()).isEqualTo(100);
        assertThat(rule.getPriority()).isEqualTo(1);
        assertThat(rule.getActive()).isTrue();
        verify(rules).save(rule);
    }

    @ParameterizedTest
    @CsvSource({"39, PASS, 39", "40, REVIEW, 40", "74, REVIEW, 74", "75, REJECT, 75", "110, REJECT, 100"})
    void shouldRecordRiskDecisionAndMatchingOutboxPayload(int score, String decision, int reportedScore) throws Exception {
        DetectionRule rule = new DetectionRule();
        rule.setId(42L);
        rule.setName("test amount check");
        rule.setConditionExpr("amount>1000");
        rule.setScore(score);
        when(whitelist.findAll()).thenReturn(List.of());
        when(rules.findByActiveOrderByPriorityAsc(true)).thenReturn(List.of(rule));
        when(checks.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var check = service.evaluate(Map.of("orderId", "test-order", "customerId", "test-customer",
                "channel", "WEB", "amount", 1001));

        assertThat(check.getDecision()).isEqualTo(decision);
        assertThat(check.getRiskScore()).isEqualTo(reportedScore);
        assertThat(json.readTree(check.getTriggeredRulesJson()).at("/0/ruleId").asText()).isEqualTo("42");
        var payload = ArgumentCaptor.forClass(String.class);
        verify(outbox).enqueue(eq("detection"), eq(check.getCheckNo()), eq("detection.risk.evaluated.v1"),
                payload.capture(), eq("detection.events"));
        assertThat(json.readTree(payload.getValue()).at("/decision").asText()).isEqualTo(decision);
        assertThat(json.readTree(payload.getValue()).at("/riskScore").asInt(-1)).isEqualTo(reportedScore);
    }
}
